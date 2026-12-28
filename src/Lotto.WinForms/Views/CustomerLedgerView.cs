using System.Drawing;
using System.Windows.Forms;
using Lotto.Application.Interfaces;
using Lotto.Application.Services;
using Lotto.Domain.Enums;
using Lotto.Domain.Services;
using Lotto.WinForms.Helpers;
using Lotto.WinForms.Theme;

namespace Lotto.WinForms.Views;

public sealed class CustomerLedgerView : UserControl
{
    private readonly ILottoRepository _repo;
    private readonly LottoWorkspaceService _workspace;
    private readonly IExcelExporter _exporter;
    private readonly IReportPrintService _printService;
    private readonly FlowLayoutPanel _kpiPanel = new();
    private readonly TextBox _txtSearch = new() { PlaceholderText = "ค้นหาชื่อลูกค้า...", Width = 220 };
    private readonly DataGridView _gridCustomers = new();
    private readonly DataGridView _gridDetail = new();
    private long _periodId;
    private CustomerLedgerReport? _currentReport;

    public CustomerLedgerView(
        ILottoRepository repo,
        LottoWorkspaceService workspace,
        IExcelExporter exporter,
        IReportPrintService printService)
    {
        _repo = repo;
        _workspace = workspace;
        _exporter = exporter;
        _printService = printService;
        Dock = DockStyle.Fill;
        BackColor = AppTheme.ContentBackground;
        Font = AppTheme.BodyFont;
        BuildUi();
    }

    private void BuildUi()
    {
        var root = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            Padding = new Padding(16),
            ColumnCount = 1,
            RowCount = 4
        };
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.Percent, 100));

        root.Controls.Add(new Label
        {
            Text = "11. สรุปยอดหนี้ / รางวัลรายลูกค้า (DBTP / DB)",
            Font = AppTheme.TitleFont,
            ForeColor = AppTheme.NavBackground,
            AutoSize = true,
            Margin = new Padding(0, 0, 0, 8)
        }, 0, 0);

        _kpiPanel.Dock = DockStyle.Fill;
        _kpiPanel.AutoSize = true;
        _kpiPanel.WrapContents = true;
        _kpiPanel.Margin = new Padding(0, 0, 0, 8);
        root.Controls.Add(_kpiPanel, 0, 1);

        var bar = new FlowLayoutPanel { Dock = DockStyle.Fill, AutoSize = true, Padding = new Padding(0, 0, 0, 8) };
        _txtSearch.TextChanged += (_, _) => ApplyFilter();
        var btnClear = new Button { Text = "ล้างค้นหา", Width = 90, Height = 28 };
        btnClear.Click += (_, _) => _txtSearch.Clear();
        var btnExport = new Button { Text = "Export .xlsx", Width = 110, Height = 28, BackColor = AppTheme.Success, ForeColor = Color.White, FlatStyle = FlatStyle.Flat };
        btnExport.FlatAppearance.BorderSize = 0;
        btnExport.Click += async (_, _) => await ExportAsync();
        var btnPrint = new Button { Text = "พิมพ์รายงาน", Width = 100, Height = 28 };
        btnPrint.Click += (_, _) =>
        {
            if (_currentReport is not null) _printService.PrintCustomerLedger(_currentReport);
        };
        bar.Controls.AddRange([_txtSearch, btnClear, btnExport, btnPrint]);
        root.Controls.Add(bar, 0, 2);

        var split = new SplitContainer { Dock = DockStyle.Fill, Orientation = Orientation.Horizontal, SplitterDistance = 260 };

        GridHelper.ConfigureStandardGrid(_gridCustomers);
        GridHelper.AddTextColumn(_gridCustomers, "CustomerName", "ชื่อลูกค้า", 200);
        GridHelper.AddTextColumn(_gridCustomers, "TotalPurchase", "ยอดซื้อรวม", 140, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridCustomers, "TotalPayout", "ยอดถูกรางวัล", 140, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridCustomers, "NetBalance", "ยอดหนี้สุทธิ (+เก็บ/-จ่าย)", 180, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        _gridCustomers.Dock = DockStyle.Fill;
        _gridCustomers.SelectionChanged += async (_, _) => await LoadSelectedCustomerLinesAsync();
        split.Panel1.Controls.Add(_gridCustomers);

        var detailGrp = new GroupBox { Text = "รายละเอียดโพยของลูกค้าที่เลือก", Dock = DockStyle.Fill, Font = AppTheme.SectionFont, BackColor = AppTheme.CardBackground, Padding = new Padding(6) };
        GridHelper.ConfigureStandardGrid(_gridDetail);
        GridHelper.AddTextColumn(_gridDetail, "BetTypeLabel", "ประเภท", 150);
        GridHelper.AddTextColumn(_gridDetail, "NumberText", "เลข", 80, DataGridViewContentAlignment.MiddleCenter);
        GridHelper.AddTextColumn(_gridDetail, "Amount", "ยอดเงิน", 120, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridDetail, "SlipId", "โพย #", 80, DataGridViewContentAlignment.MiddleRight);
        _gridDetail.Dock = DockStyle.Fill;
        detailGrp.Controls.Add(_gridDetail);
        split.Panel2.Controls.Add(detailGrp);

        root.Controls.Add(split, 0, 3);
        Controls.Add(root);
    }

    public async Task LoadPeriodAsync(long periodId)
    {
        _periodId = periodId;
        var report = await _workspace.CalculateCustomerLedgerAsync(periodId);
        _currentReport = report;

        _kpiPanel.Controls.Clear();
        AddKpi("ซื้อรวมทั้งหมด", report.TotalPurchaseAll.ToString("#,##0.00"), AppTheme.NavBackground);
        AddKpi("จ่ายรางวัลรวม", report.TotalPayoutAll.ToString("#,##0.00"), AppTheme.Danger);
        AddKpi("ยอดเก็บหนี้รวม", report.TotalReceivable.ToString("#,##0.00"), AppTheme.Success);
        AddKpi("จำนวนคนที่ต้องจ่าย", $"{report.CustomersToPayCount} คน", AppTheme.Warning);
        AddKpi("ยอดสุทธิทั้งหมด", report.NetOverall.ToString("#,##0.00"), report.NetOverall < 0 ? AppTheme.Danger : AppTheme.Primary);

        ApplyFilter();
    }

    private void ApplyFilter()
    {
        if (_currentReport is null) return;
        var q = _txtSearch.Text.Trim();
        var filtered = string.IsNullOrEmpty(q)
            ? _currentReport.Rows.ToList()
            : _currentReport.Rows.Where(r => r.CustomerName.Contains(q, StringComparison.OrdinalIgnoreCase)).ToList();

        _gridCustomers.DataSource = new BindingSource { DataSource = filtered };
    }

    private async Task LoadSelectedCustomerLinesAsync()
    {
        if (_gridCustomers.CurrentRow?.DataBoundItem is not CustomerLedgerRow row) return;
        var lines = await _repo.GetBetLinesAsync(_periodId, customerFilter: row.CustomerName);
        var exact = lines.Where(l => l.CustomerId == row.CustomerId)
            .Select(static l => new DetailRow(l.BetType.ToThaiLabel(), l.NumberText, l.Amount, l.SlipId))
            .ToList();
        _gridDetail.DataSource = new BindingSource { DataSource = exact };
    }

    private void AddKpi(string label, string text, Color accent)
    {
        var card = new TableLayoutPanel
        {
            AutoSize = true,
            AutoSizeMode = AutoSizeMode.GrowAndShrink,
            MinimumSize = new Size(205, 0),
            ColumnCount = 1,
            RowCount = 2,
            BackColor = AppTheme.CardBackground,
            BorderStyle = BorderStyle.FixedSingle,
            Margin = new Padding(0, 0, 8, 6),
            Padding = new Padding(12, 8, 12, 8)
        };
        card.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        card.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        card.Controls.Add(new Label { Text = label, AutoSize = true, Font = AppTheme.BodyFont, ForeColor = AppTheme.TextMuted, Margin = new Padding(0, 0, 0, 4) }, 0, 0);
        card.Controls.Add(new Label { Text = text, AutoSize = true, Font = new Font("Segoe UI", 15f, FontStyle.Bold), ForeColor = accent, Margin = new Padding(0) }, 0, 1);
        _kpiPanel.Controls.Add(card);
    }

    private async Task ExportAsync()
    {
        if (_currentReport is null) return;
        using var sfd = new SaveFileDialog
        {
            Filter = "Excel Workbook (*.xlsx)|*.xlsx",
            FileName = $"report_{DateTime.Now:yyyyMMdd_HHmmss}.xlsx"
        };
        if (sfd.ShowDialog(this) != DialogResult.OK) return;

        await _exporter.ExportCustomerLedgerAsync(_currentReport, sfd.FileName);
        MessageBox.Show($"Export สำเร็จ:\n{sfd.FileName}", "สำเร็จ", MessageBoxButtons.OK, MessageBoxIcon.Information);
    }

    private sealed record DetailRow(string BetTypeLabel, string NumberText, decimal Amount, long SlipId);
}
