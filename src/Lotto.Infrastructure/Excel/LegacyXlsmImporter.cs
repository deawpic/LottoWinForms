using System.Text.Json;
using ClosedXML.Excel;
using Lotto.Application.Interfaces;
using Lotto.Domain.Entities;
using Lotto.Domain.Enums;
using Lotto.Domain.Services;

namespace Lotto.Infrastructure.Excel;

/// <summary>
/// Read-only OOXML importer for legacy lotto_v3.xlsm.
/// NEVER loads or executes VBA macros (zero Excel COM dependency).
/// </summary>
public sealed class LegacyXlsmImporter(ILottoRepository repo) : ILegacyXlsmImporter
{
    public async Task<ImportSummary> ImportAsync(string xlsmPath, long targetPeriodId, bool replaceExistingImports = true, CancellationToken ct = default)
    {
        if (!File.Exists(xlsmPath))
            throw new FileNotFoundException("ไม่พบไฟล์ .xlsm ที่เลือก", xlsmPath);

        return await Task.Run(async () =>
        {
            var warnings = new List<string>();
            var rates = new Dictionary<BetType, int>(PayoutCalculator.DefaultBaseRates);
            var limits = new List<NumberLimit>();
            var slips = new List<(string CustomerName, EntryMode Mode, string RawInput, IReadOnlyList<BetLineDraft> Lines)>();
            DrawResults? results = null;
            int ratesCount = 0;
            int resultsCount = 0;

            using var stream = new FileStream(xlsmPath, FileMode.Open, FileAccess.Read, FileShare.ReadWrite);
            using var workbook = new XLWorkbook(stream);

            // 1. RATELIMIT (optional — single-sheet SELL_import.xlsm has no RATELIMIT)
            var wsRate = FindWorksheet(workbook, "RATELIMIT");
            if (wsRate is not null)
            {
                (string Cell, BetType Type)[] rateMap =
                [
                    ("C3", BetType.TwoUp),
                    ("C4", BetType.TwoDown),
                    ("C5", BetType.ThreeUp),
                    ("C6", BetType.ThreeDown),
                    ("C7", BetType.RunTwo),
                    ("C8", BetType.RunThree),
                    ("C9", BetType.ThreeToad)
                ];

                foreach (var (cellAddr, bt) in rateMap)
                {
                    decimal v = ExcelSafety.ReadDecimal(wsRate.Cell(cellAddr));
                    if (v > 0m)
                    {
                        rates[bt] = (int)decimal.Round(v, 0, MidpointRounding.AwayFromZero);
                        ratesCount++;
                    }
                }

                // 2-digit limits: E4:F103
                for (int row = 4; row <= 103; row++)
                {
                    var num = ExcelSafety.NormalizeImportedNumber(wsRate.Cell(row, 5), 2);
                    if (string.IsNullOrEmpty(num)) continue;
                    decimal mult = ExcelSafety.ReadDecimal(wsRate.Cell(row, 6));
                    if (mult >= 0m && mult <= 1m)
                        limits.Add(new NumberLimit(targetPeriodId, 2, num, mult));
                }

                // 3-digit limits: H4:I103
                for (int row = 4; row <= 103; row++)
                {
                    var num = ExcelSafety.NormalizeImportedNumber(wsRate.Cell(row, 8), 3);
                    if (string.IsNullOrEmpty(num)) continue;
                    decimal mult = ExcelSafety.ReadDecimal(wsRate.Cell(row, 9));
                    if (mult >= 0m && mult <= 1m)
                        limits.Add(new NumberLimit(targetPeriodId, 3, num, mult));
                }
            }
            else
            {
                warnings.Add("ไม่พบชีต RATELIMIT — ใช้อัตราจ่ายและเลขอั้นเดิม");
            }

            // 2. SELL (7 groups starting row 29) — fallback to sole sheet if workbook has only 1 sheet
            var wsSell = FindWorksheet(workbook, "SELL")
                ?? (workbook.Worksheets.Count == 1 ? workbook.Worksheets.First() : null);
            bool hasSellSheet = wsSell is not null;
            if (wsSell is not null)
            {
                (int NumCol, int AmtCol, int CustCol, BetType Type)[] groups =
                [
                    (2, 3, 4, BetType.TwoUp),         // B:D
                    (6, 7, 8, BetType.TwoDown),       // F:H
                    (10, 11, 12, BetType.ThreeUp),    // J:L
                    (14, 15, 16, BetType.ThreeDown),  // N:P
                    (18, 19, 20, BetType.RunTwo),     // R:T
                    (22, 23, 24, BetType.RunThree),   // V:X
                    (26, 27, 28, BetType.ThreeToadAdj)// Z:AB
                ];

                int lastRow = wsSell.LastRowUsed()?.RowNumber() ?? 28;
                foreach (var (numCol, amtCol, custCol, bt) in groups)
                {
                    int digitLen = bt.DigitLength();
                    for (int row = 29; row <= lastRow; row++)
                    {
                        ct.ThrowIfCancellationRequested();
                        var numCell = wsSell.Cell(row, numCol);
                        var amtCell = wsSell.Cell(row, amtCol);
                        if (numCell.IsEmpty() && amtCell.IsEmpty()) continue;

                        decimal amount = ExcelSafety.ReadDecimal(amtCell);
                        if (amount == 0m) continue;

                        var num = bt == BetType.ThreeToadAdj
                            ? (ExcelSafety.NormalizeImportedNumber(numCell, 3) is { Length: > 0 } n3 ? n3 : "ADJ")
                            : ExcelSafety.NormalizeImportedNumber(numCell, digitLen);

                        if (string.IsNullOrEmpty(num)) continue;

                        var cust = wsSell.Cell(row, custCol).GetString().Trim();
                        if (string.IsNullOrEmpty(cust)) cust = "ลูกค้าทั่วไป";

                        slips.Add((cust, EntryMode.ImportXlsm, $"XLSM:{bt.ToDbCode()}:{num}|{amount}", [new BetLineDraft(bt, num, amount)]));
                    }
                }
            }
            else
            {
                warnings.Add("ไม่พบชีต SELL — ไม่มีรายการโพยให้นำเข้า");
            }

            // 3. PRIZE (C6:N6)
            var wsPrize = FindWorksheet(workbook, "PRIZE");
            if (wsPrize is not null)
            {
                string Slot(int col, int digits)
                {
                    var n = ExcelSafety.NormalizeImportedNumber(wsPrize.Cell(6, col), digits);
                    if (!string.IsNullOrEmpty(n)) resultsCount++;
                    return string.IsNullOrEmpty(n) ? "-" : n;
                }

                results = new DrawResults(
                    Slot(3, 2), Slot(4, 2), Slot(5, 3),
                    Slot(6, 3), Slot(7, 3), Slot(8, 3), Slot(9, 3),
                    Slot(10, 1), Slot(11, 1),
                    Slot(12, 1), Slot(13, 1), Slot(14, 1));
            }

            // Persist cleanly into SQLite
            if (ratesCount > 0)
                await repo.SavePayoutRatesAsync(targetPeriodId, rates, ct);
            if (limits.Count > 0)
                await repo.ReplaceNumberLimitsAsync(targetPeriodId, limits, ct);

            if (hasSellSheet && replaceExistingImports)
                await repo.DeleteSlipsByEntryModeAsync(targetPeriodId, EntryMode.ImportXlsm, ct);

            int linesImported = slips.Count > 0
                ? await repo.BulkImportBetsAsync(targetPeriodId, slips, ct)
                : 0;

            if (results is not null)
                await repo.SaveDrawResultsAsync(targetPeriodId, results, ct);

            await repo.LogAuditAsync(targetPeriodId, "IMPORT_XLSM",
                JsonSerializer.Serialize(new
                {
                    source = Path.GetFileName(xlsmPath),
                    ratesCount,
                    limitsCount = limits.Count,
                    linesImported,
                    resultsCount,
                    replaceExistingImports
                }), ct);

            return new ImportSummary(ratesCount, limits.Count, linesImported, resultsCount, warnings);
        }, ct);
    }

    private static IXLWorksheet? FindWorksheet(XLWorkbook workbook, string targetName) =>
        workbook.Worksheets.FirstOrDefault(ws =>
            string.Equals(ws.Name.Trim(), targetName, StringComparison.OrdinalIgnoreCase));
}
