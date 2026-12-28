using System.Text.Json;
using Lotto.Application.Interfaces;
using Lotto.Application.Validators;
using Lotto.Domain.Entities;
using Lotto.Domain.Enums;
using Lotto.Domain.Services;
using Lotto.Domain.ValueObjects;

namespace Lotto.Application.Services;

public sealed record FastEntryRowRequest(
    long PeriodId,
    string CustomerName,
    EntryMode Mode,
    string NumberInput,
    string Amount1Raw,
    string Amount2Raw,
    string Amount3Raw = "");

public sealed record SubmitSlipResult(
    bool Success,
    long SlipId,
    int ExpandedLineCount,
    decimal TotalAmount,
    string Message);

public sealed record ClearResult(
    bool Success,
    int DeletedRows,
    decimal DeletedAmount,
    string? BackupPath,
    string Message);

public sealed record SalesSummarySnapshot(
    decimal TotalTwoUp,
    decimal TotalTwoDown,
    decimal TotalThreeUp,
    decimal TotalThreeDown,
    decimal TotalRunTwo,
    decimal TotalRunThree,
    decimal TotalToadAdjustment,
    decimal GrandTotal,
    IReadOnlyDictionary<BetType, IReadOnlyList<NumberAggregate>> ByType);

public sealed class PeriodService(ILottoRepository repo, IBackupService backupService)
{
    public async Task<IReadOnlyList<DrawPeriod>> EnsureInitializedAsync(CancellationToken ct = default)
    {
        await repo.InitializeDatabaseAsync(ct);
        var periods = await repo.GetPeriodsAsync(ct);
        if (periods.Count == 0)
        {
            var code = DateTime.Now.ToString("yyyy-MM-dd");
            await repo.CreatePeriodAsync(code, $"งวดวันที่ {code}", ct);
            periods = await repo.GetPeriodsAsync(ct);
        }
        return periods;
    }

    public Task<IReadOnlyList<DrawPeriod>> GetPeriodsAsync(CancellationToken ct = default) =>
        repo.GetPeriodsAsync(ct);

    public async Task<DrawPeriod> CreatePeriodAsync(string periodCode, string title, CancellationToken ct = default)
    {
        if (string.IsNullOrWhiteSpace(periodCode))
            throw new ArgumentException("กรุณาระบุรหัสงวด");
        if (string.IsNullOrWhiteSpace(title))
            title = $"งวดวันที่ {periodCode.Trim()}";

        var created = await repo.CreatePeriodAsync(periodCode.Trim(), title.Trim(), ct);
        await repo.LogAuditAsync(created.Id, "CREATE_PERIOD",
            JsonSerializer.Serialize(new { created.PeriodCode, created.Title }), ct);
        return created;
    }

    public Task<string> BackupNowAsync(string reasonTag = "manual", string? targetDirectory = null, CancellationToken ct = default) =>
        string.IsNullOrWhiteSpace(targetDirectory)
            ? backupService.CreateBackupAsync(reasonTag, ct)
            : backupService.CreateBackupToDirectoryAsync(reasonTag, targetDirectory, ct);

    public async Task<string> RestoreBackupAsync(string backupFilePath, CancellationToken ct = default)
    {
        string safetyBackupPath = await backupService.RestoreBackupAsync(backupFilePath, ct);
        await repo.InitializeDatabaseAsync(ct);
        await repo.LogAuditAsync(null, "RESTORE_BACKUP",
            JsonSerializer.Serialize(new
            {
                restoredFrom = Path.GetFileName(backupFilePath),
                safetyBackupPath
            }), ct);
        return safetyBackupPath;
    }

    public string? GetLastBackupTimeText() => backupService.GetLastBackupTimeText();
    public string DatabasePath => repo.DatabasePath;
    public string BackupDirectory => backupService.BackupDirectory;
}

public sealed class BetEntryService(
    ILottoRepository repo,
    IBackupService backupService,
    ConfirmationTokenService tokenService,
    NumberExpansionService expansionService)
{
    public async Task<SubmitSlipResult> SubmitFastEntryAsync(FastEntryRowRequest req, CancellationToken ct = default)
    {
        if (!InputValidator.TryValidateCustomerName(req.CustomerName, out var customerName, out var custErr))
            return new SubmitSlipResult(false, 0, 0, 0m, custErr);

        if (!InputValidator.TryParsePositiveAmount(req.Amount1Raw, out decimal amt1, out var err1))
            return new SubmitSlipResult(false, 0, 0, 0m, err1);
        if (!InputValidator.TryParsePositiveAmount(req.Amount2Raw, out decimal amt2, out var err2))
            return new SubmitSlipResult(false, 0, 0, 0m, err2);
        if (!InputValidator.TryParsePositiveAmount(req.Amount3Raw, out decimal amt3, out var err3))
            return new SubmitSlipResult(false, 0, 0, 0m, err3);

        if (amt1 <= 0m && amt2 <= 0m && amt3 <= 0m)
            return new SubmitSlipResult(false, 0, 0, 0m, "กรุณากรอกยอดเงินอย่างน้อย 1 ช่อง");

        int digitLen = req.Mode switch
        {
            EntryMode.TwoDirect => 2,
            EntryMode.ThreeDirectToad or EntryMode.ThreePerm => 3,
            EntryMode.Run or EntryMode.Door19 => 1,
            _ => 2
        };

        if (!LotteryNumber.TryParse(req.NumberInput, digitLen, out var num, out var numErr))
            return new SubmitSlipResult(false, 0, 0, 0m, numErr);

        IReadOnlyList<BetLineDraft> drafts;
        switch (req.Mode)
        {
            case EntryMode.TwoDirect:
                drafts = expansionService.ExpandTwoDigit(num.Value, amt1, amt2);
                break;

            case EntryMode.ThreeDirectToad:
                var rates = await repo.GetPayoutRatesAsync(req.PeriodId, ct);
                decimal rate3Up = rates.TryGetValue(BetType.ThreeUp, out var r3) ? r3 : PayoutCalculator.DefaultBaseRates[BetType.ThreeUp];
                decimal rate3Toad = rates.TryGetValue(BetType.ThreeToad, out var rt) ? rt : PayoutCalculator.DefaultBaseRates[BetType.ThreeToad];
                drafts = expansionService.ExpandThreeDigitWithToad(num.Value, amt1, amt2, amt3, rate3Up, rate3Toad);
                break;

            case EntryMode.ThreePerm:
                drafts = expansionService.ExpandThreeDigitPerm(num.Value, amt1, amt2);
                break;

            case EntryMode.Run:
                drafts = expansionService.ExpandRun(num.Value, amt1, amt2);
                break;

            case EntryMode.Door19:
                drafts = expansionService.ExpandDoor19(num.Value, amt1, amt2);
                break;

            default:
                return new SubmitSlipResult(false, 0, 0, 0m, "โหมดการกรอกไม่ถูกต้อง");
        }

        if (drafts.Count == 0)
            return new SubmitSlipResult(false, 0, 0, 0m, "ไม่มีรายการให้บันทึก");

        string rawInput = $"{num.Value}|{amt1}|{amt2}|{amt3}";
        long slipId = await repo.InsertSlipWithLinesAsync(req.PeriodId, customerName, req.Mode, rawInput, drafts, ct);
        decimal total = drafts.Sum(static d => d.Amount);
        return new SubmitSlipResult(true, slipId, drafts.Count, total,
            $"บันทึกสำเร็จ #{slipId}: {customerName} ({num.Value}) {drafts.Count} รายการ รวม {total:#,##0.##} บาท");
    }

    public Task<int> UndoLastSlipAsync(long periodId, CancellationToken ct = default) =>
        repo.DeleteLastSlipAsync(periodId, ct);

    public Task<int> DeleteSlipAsync(long periodId, long slipId, CancellationToken ct = default) =>
        repo.DeleteSlipAsync(periodId, slipId, ct);

    public async Task<(int DeletedRows, decimal DeletedAmount)> DeleteSelectedLinesAsync(
        long periodId,
        IReadOnlyList<long> lineIds,
        CancellationToken ct = default)
    {
        if (lineIds.Count == 0)
            return (0, 0m);

        var (deletedRows, deletedAmount) = await repo.DeleteBetLinesAsync(periodId, lineIds, ct);
        if (deletedRows > 0)
        {
            await repo.LogAuditAsync(periodId, "DELETE_SELECTED_LINES",
                JsonSerializer.Serialize(new { deletedRows, deletedAmount, sampleIds = lineIds.Take(20).ToArray() }), ct);
        }
        return (deletedRows, deletedAmount);
    }

    public async Task<ClearResult> ClearBetsAsync(
        long periodId,
        BetType? betType,
        string expectedToken,
        string enteredToken,
        CancellationToken ct = default)
    {
        if (!tokenService.Verify(expectedToken, enteredToken))
            return new ClearResult(false, 0, 0m, null, "รหัสยืนยัน 4 หลักไม่ถูกต้อง — ยกเลิกการลบข้อมูล");

        var tag = betType.HasValue ? $"pre_clear_{betType.Value.ToDbCode()}" : "pre_clear_ALL";
        var backupPath = await backupService.CreateBackupAsync(tag, ct);

        var (deletedRows, deletedAmount) = await repo.ClearBetsAsync(periodId, betType, ct);
        await repo.LogAuditAsync(periodId, betType.HasValue ? "CLEAR_TYPE" : "CLEAR_ALL",
            JsonSerializer.Serialize(new
            {
                betType = betType?.ToDbCode() ?? "ALL",
                deletedRows,
                deletedAmount,
                backupPath
            }), ct);

        return new ClearResult(true, deletedRows, deletedAmount, backupPath,
            $"ล้างข้อมูลสำเร็จ {deletedRows:#,##0} รายการ ({deletedAmount:#,##0.##} บาท) — สำรองข้อมูลไว้แล้ว");
    }

    public Task<(int Count, decimal TotalAmount)> GetBetTotalsAsync(long periodId, BetType? betType = null, CancellationToken ct = default) =>
        repo.GetBetTotalsAsync(periodId, betType, ct);
}

public sealed class LottoWorkspaceService(
    ILottoRepository repo,
    RiskCutEngine riskCutEngine,
    PrizeSettlementEngine prizeEngine,
    CustomerLedgerEngine ledgerEngine)
{
    public async Task<SalesSummarySnapshot> GetSalesSummaryAsync(long periodId, CancellationToken ct = default)
    {
        var dict = new Dictionary<BetType, IReadOnlyList<NumberAggregate>>(6);
        foreach (var bt in BetTypeExtensions.CutEligibleTypes)
            dict[bt] = await repo.GetNumberAggregatesAsync(periodId, bt, ct);

        decimal twoUp = dict[BetType.TwoUp].Sum(static x => x.TotalSell);
        decimal twoDown = dict[BetType.TwoDown].Sum(static x => x.TotalSell);
        decimal threeUp = dict[BetType.ThreeUp].Sum(static x => x.TotalSell);
        decimal threeDown = dict[BetType.ThreeDown].Sum(static x => x.TotalSell);
        decimal runTwo = dict[BetType.RunTwo].Sum(static x => x.TotalSell);
        decimal runThree = dict[BetType.RunThree].Sum(static x => x.TotalSell);
        decimal toadAdj = await repo.GetToadAdjustmentTotalAsync(periodId, ct);

        return new SalesSummarySnapshot(
            twoUp, twoDown, threeUp, threeDown, runTwo, runThree, toadAdj,
            twoUp + twoDown + threeUp + threeDown + runTwo + runThree + toadAdj,
            dict);
    }

    public async Task<(RiskCutReport Report, RiskFormula SelectedFormula)> CalculateRiskCutAsync(
        long periodId,
        BetType betType,
        int? rankOverride = null,
        RiskFormula? formulaOverride = null,
        CancellationToken ct = default)
    {
        var rates = await repo.GetPayoutRatesAsync(periodId, ct);
        decimal baseRate = rates.TryGetValue(betType, out var r)
            ? r
            : PayoutCalculator.DefaultBaseRates[betType];

        Dictionary<string, decimal>? limits = null;
        if (betType is BetType.TwoUp or BetType.TwoDown)
        {
            var rawLimits = await repo.GetNumberLimitsAsync(periodId, 2, ct);
            limits = rawLimits.ToDictionary(static x => x.NumberText, static x => x.Multiplier, StringComparer.Ordinal);
        }
        else if (betType is BetType.ThreeUp or BetType.ThreeDown)
        {
            var rawLimits = await repo.GetNumberLimitsAsync(periodId, 3, ct);
            limits = rawLimits.ToDictionary(static x => x.NumberText, static x => x.Multiplier, StringComparer.Ordinal);
        }

        var cfg = await repo.GetRiskCutConfigAsync(periodId, betType, ct);
        int rank = rankOverride ?? cfg?.RankValue ?? betType.DefaultRank();
        rank = Math.Clamp(rank, 1, betType.NumberSpaceSize());
        RiskFormula selected = formulaOverride ?? cfg?.SelectedFormula ?? RiskFormula.Formula1;

        var aggregates = await repo.GetNumberAggregatesAsync(periodId, betType, ct);
        decimal toadAdj = betType == BetType.ThreeUp ? await repo.GetToadAdjustmentTotalAsync(periodId, ct) : 0m;

        var report = riskCutEngine.Calculate(betType, aggregates, baseRate, limits, rank, toadAdj);
        if (rankOverride.HasValue || formulaOverride.HasValue)
            await repo.SaveRiskCutConfigAsync(periodId, betType, rank, selected, ct);

        return (report, selected);
    }

    public async Task<Dictionary<BetType, RiskCutReport>> CalculateAllRiskCutsAsync(long periodId, CancellationToken ct = default)
    {
        var dict = new Dictionary<BetType, RiskCutReport>(6);
        foreach (var bt in BetTypeExtensions.CutEligibleTypes)
        {
            var (report, _) = await CalculateRiskCutAsync(periodId, bt, null, null, ct);
            dict[bt] = report;
        }
        return dict;
    }

    public async Task<PrizeSettlementResult> CalculatePrizeSettlementAsync(
        long periodId,
        DrawResults? overrideResults = null,
        CancellationToken ct = default)
    {
        var results = overrideResults ?? await repo.GetDrawResultsAsync(periodId, ct);
        if (overrideResults is not null)
            await repo.SaveDrawResultsAsync(periodId, overrideResults, ct);

        var reports = await CalculateAllRiskCutsAsync(periodId, ct);
        decimal toadAdj = await repo.GetToadAdjustmentTotalAsync(periodId, ct);
        return prizeEngine.Calculate(results, reports, toadAdj);
    }

    public async Task<DrawResults> FindMaxCaseAsync(long periodId, CancellationToken ct = default)
    {
        var reports = await CalculateAllRiskCutsAsync(periodId, ct);
        return prizeEngine.FindMaxCase(reports);
    }

    public async Task<CustomerLedgerReport> CalculateCustomerLedgerAsync(long periodId, CancellationToken ct = default)
    {
        var lines = await repo.GetBetLinesAsync(periodId, ct: ct);
        var results = await repo.GetDrawResultsAsync(periodId, ct);
        var rates = await repo.GetPayoutRatesAsync(periodId, ct);
        var limits2 = (await repo.GetNumberLimitsAsync(periodId, 2, ct))
            .ToDictionary(static x => x.NumberText, static x => x.Multiplier, StringComparer.Ordinal);
        var limits3 = (await repo.GetNumberLimitsAsync(periodId, 3, ct))
            .ToDictionary(static x => x.NumberText, static x => x.Multiplier, StringComparer.Ordinal);

        return ledgerEngine.Calculate(lines, results, rates, limits2, limits3);
    }
}
