using System.Windows.Forms;
using Lotto.Application.Interfaces;
using Lotto.Application.Services;
using Lotto.Domain.Services;
using Lotto.Infrastructure.Backup;
using Lotto.Infrastructure.Excel;
using Lotto.Infrastructure.Persistence;
using Lotto.WinForms.Services;
using Lotto.WinForms.Shell;
using Lotto.WinForms.Views;
using Microsoft.Extensions.DependencyInjection;

namespace Lotto.WinForms;

internal static class Program
{
    [STAThread]
    private static void Main()
    {
        ApplicationConfiguration.Initialize();
        System.Windows.Forms.Application.SetHighDpiMode(HighDpiMode.PerMonitorV2);

        System.Windows.Forms.Application.ThreadException += (_, e) =>
            MessageBox.Show($"เกิดข้อผิดพลาดที่ไม่คาดคิด:\n{e.Exception.Message}", "ข้อผิดพลาด", MessageBoxButtons.OK, MessageBoxIcon.Error);

        AppDomain.CurrentDomain.UnhandledException += (_, e) =>
        {
            if (e.ExceptionObject is Exception ex)
                MessageBox.Show($"เกิดข้อผิดพลาดร้ายแรง:\n{ex.Message}", "ข้อผิดพลาด", MessageBoxButtons.OK, MessageBoxIcon.Error);
        };

        var services = new ServiceCollection();

        // Domain
        services.AddSingleton<NumberExpansionService>();
        services.AddSingleton<RiskCutEngine>();
        services.AddSingleton<PrizeSettlementEngine>();
        services.AddSingleton<CustomerLedgerEngine>();

        // Infrastructure
        services.AddSingleton(_ => new SqliteConnectionFactory());
        services.AddSingleton<ILottoRepository, LottoRepository>();
        services.AddSingleton<IBackupService, SqliteBackupService>();
        services.AddSingleton<ILegacyXlsmImporter, LegacyXlsmImporter>();
        services.AddSingleton<IExcelExporter, ExcelExporter>();
        services.AddSingleton<IReportPrintService, ReportPrintService>();

        // Application
        services.AddSingleton<ConfirmationTokenService>();
        services.AddSingleton<PeriodService>();
        services.AddSingleton<BetEntryService>();
        services.AddSingleton<LottoWorkspaceService>();

        // WinForms Views & Shell
        services.AddSingleton<RateLimitView>();
        services.AddSingleton<FastEntryView>();
        services.AddSingleton<BetListView>();
        services.AddSingleton<SalesSummaryView>();
        services.AddSingleton<RiskCutView>();
        services.AddSingleton<PrizeSummaryView>();
        services.AddSingleton<CustomerLedgerView>();
        services.AddSingleton<MainForm>();

        using var provider = services.BuildServiceProvider();
        var mainForm = provider.GetRequiredService<MainForm>();
        System.Windows.Forms.Application.Run(mainForm);
    }
}
