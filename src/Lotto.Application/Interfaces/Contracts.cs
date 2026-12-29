using Lotto.Domain.Entities;
using Lotto.Domain.Enums;
using Lotto.Domain.Services;

namespace Lotto.Application.Interfaces;

public interface ILottoRepository
{
    Task InitializeDatabaseAsync(CancellationToken ct = default);

    // Draw periods
    Task<IReadOnlyList<DrawPeriod>> GetPeriodsAsync(CancellationToken ct = default);
    Task<DrawPeriod?> GetPeriodByIdAsync(long periodId, CancellationToken ct = default);
    Task<DrawPeriod> CreatePeriodAsync(string periodCode, string title, CancellationToken ct = default);
    Task UpdatePeriodStatusAsync(long periodId, PeriodStatus status, CancellationToken ct = default);

    // Rates & Limits
    Task<IReadOnlyDictionary<BetType, int>> GetPayoutRatesAsync(long periodId, CancellationToken ct = default);
    Task SavePayoutRatesAsync(long periodId, IReadOnlyDictionary<BetType, int> rates, CancellationToken ct = default);
    Task<IReadOnlyList<NumberLimit>> GetNumberLimitsAsync(long periodId, int digitLength, CancellationToken ct = default);
    Task UpsertNumberLimitAsync(long periodId, int digitLength, string numberText, decimal multiplier, CancellationToken ct = default);
    Task DeleteNumberLimitAsync(long periodId, int digitLength, string numberText, CancellationToken ct = default);
    Task ReplaceNumberLimitsAsync(long periodId, IReadOnlyList<NumberLimit> limits, CancellationToken ct = default);

    // Bets & Slips
    Task<long> InsertSlipWithLinesAsync(
        long periodId,
        string customerName,
        EntryMode entryMode,
        string rawInput,
        IReadOnlyList<BetLineDraft> lines,
        CancellationToken ct = default);

    Task<int> BulkImportBetsAsync(
        long periodId,
        IReadOnlyList<(string CustomerName, EntryMode Mode, string RawInput, IReadOnlyList<BetLineDraft> Lines)> slips,
        CancellationToken ct = default);

    Task<IReadOnlyList<BetLine>> GetBetLinesAsync(long periodId, BetType? betType = null, string? customerFilter = null, string? numberFilter = null, CancellationToken ct = default);
    Task<IReadOnlyList<BetSlip>> GetRecentSlipsAsync(long periodId, int limit = 200, CancellationToken ct = default);
    Task<int> DeleteLastSlipAsync(long periodId, CancellationToken ct = default);
    Task<int> DeleteSlipAsync(long periodId, long slipId, CancellationToken ct = default);
    Task<int> DeleteSlipsByEntryModeAsync(long periodId, EntryMode mode, CancellationToken ct = default);
    Task<(int DeletedRows, decimal DeletedAmount)> DeleteBetLinesAsync(long periodId, IReadOnlyList<long> lineIds, CancellationToken ct = default);
    Task<(int DeletedRows, decimal DeletedAmount)> ClearBetsAsync(long periodId, BetType? betType, CancellationToken ct = default);
    Task<(int Count, decimal TotalAmount)> GetBetTotalsAsync(long periodId, BetType? betType = null, CancellationToken ct = default);

    // Aggregations
    Task<IReadOnlyList<NumberAggregate>> GetNumberAggregatesAsync(long periodId, BetType betType, CancellationToken ct = default);
    Task<decimal> GetToadAdjustmentTotalAsync(long periodId, CancellationToken ct = default);

    // Risk cut configs
    Task<RiskCutConfig?> GetRiskCutConfigAsync(long periodId, BetType betType, CancellationToken ct = default);
    Task SaveRiskCutConfigAsync(long periodId, BetType betType, int rankValue, RiskFormula selectedFormula, CancellationToken ct = default);

    // Draw results (12 slots)
    Task<DrawResults> GetDrawResultsAsync(long periodId, CancellationToken ct = default);
    Task SaveDrawResultsAsync(long periodId, DrawResults results, CancellationToken ct = default);

    // Customers & Audit
    Task<IReadOnlyList<Customer>> GetCustomersAsync(CancellationToken ct = default);
    Task LogAuditAsync(long? periodId, string action, string detailJson, CancellationToken ct = default);
    Task<IReadOnlyList<AuditLogEntry>> GetAuditLogsAsync(long? periodId, int limit = 100, CancellationToken ct = default);

    string DatabasePath { get; }
}

public interface IBackupService
{
    Task<string> CreateBackupAsync(string reasonTag = "manual", CancellationToken ct = default);
    Task<string> CreateBackupToDirectoryAsync(string reasonTag, string targetDirectory, CancellationToken ct = default);
    Task<string> RestoreBackupAsync(string backupFilePath, CancellationToken ct = default);
    Task<IReadOnlyList<string>> ListBackupsAsync(CancellationToken ct = default);
    string? GetLastBackupTimeText();
    string BackupDirectory { get; }
}

public sealed record ImportSummary(
    int PayoutRatesImported,
    int LimitsImported,
    int BetLinesImported,
    int ResultsImported,
    IReadOnlyList<string> Warnings);

public interface ILegacyXlsmImporter
{
    Task<ImportSummary> ImportAsync(string xlsmPath, long targetPeriodId, bool replaceExistingImports = true, CancellationToken ct = default);
}

public interface IExcelExporter
{
    Task ExportCutReportAsync(RiskCutReport report, string outputPath, CancellationToken ct = default);
    Task ExportPrizeReportAsync(PrizeSettlementResult result, string outputPath, CancellationToken ct = default);
    Task ExportCustomerLedgerAsync(CustomerLedgerReport report, string outputPath, CancellationToken ct = default);
}

public interface IReportPrintService
{
    void PrintRiskCutSummary(RiskCutReport report);
    void PrintPrizeSummary(PrizeSettlementResult result);
    void PrintCustomerLedger(CustomerLedgerReport report);
}
