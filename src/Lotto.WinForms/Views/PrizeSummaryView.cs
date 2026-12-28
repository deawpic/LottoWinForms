using System.Drawing;
using System.Windows.Forms;
using Lotto.Application.Interfaces;
using Lotto.Application.Services;
using Lotto.Application.Validators;
using Lotto.Domain.Entities;
using Lotto.Domain.Services;
using Lotto.WinForms.Helpers;
using Lotto.WinForms.Theme;

namespace Lotto.WinForms.Views;

public sealed class PrizeSummaryView : UserControl
{
    private readonly ILottoRepository _repo;
    private readonly LottoWorkspaceService _workspace;
    private readonly IExcelExporter _exporter;
    private readonly IReportPrintService _printService;
    private readonly ErrorProvider _errorProvider = new();

    private readonly TextBox _t2Up = MakeSlotBox(2, "2บน");
    private readonly TextBox _t2Dn = MakeSlotBox(2, "2ล่าง");
    private readonly TextBox _t3Up = MakeSlotBox(3, "3บน");
    private readonly TextBox _t3Dn1 = MakeSlotBox(3, "3ล่าง#1");
    private readonly TextBox _t3Dn2 = MakeSlotBox(3, "3ล่าง#2");
    private readonly TextBox _t3Dn3 = MakeSlotBox(3, "3ล่าง#3");
    private readonly TextBox _t3Dn4 = MakeSlotBox(3, "3ล่าง#4");
    private readonly TextBox _r21 = MakeSlotBox(1, "วิ่ง2#1");
    private readonly TextBox _r22 = MakeSlotBox(1, "วิ่ง2#2");
    private readonly TextBox _r31 = MakeSlotBox(1, "วิ่ง3#1");
    private readonly TextBox _r32 = MakeSlotBox(1, "วิ่ง3#2");
    private readonly TextBox _r33 = MakeSlotBox(1, "วิ่ง3#3");

    private readonly DataGridView _gridMatrix = new();
    private readonly Label _lblStatus = new();
    private long _periodId;
    private PrizeSettlementResult? _currentResult;

    public PrizeSummaryView(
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

    private static TextBox MakeSlotBox(int maxLen, string name)
    {
        var tb = new TextBox
        {
            MaxLength = maxLen,
            Width = 58,
            TextAlign = HorizontalAlignment.Center,
            Font = new Font("Segoe UI", 11f, FontStyle.Bold),
            AccessibleName = name,
            Text = "-"
        };
        GridHelper.WireFocusHighlight(tb);
        return tb;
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
            Text = "10. สรุปรางวัล / กำไร-ขาดทุน (เทียบ 4 โหมด: รับเองหมด / สูตร 1–3)",
            Font = AppTheme.TitleFont,
            ForeColor = AppTheme.NavBackground,
            AutoSize = true,
            Margin = new Padding(0, 0, 0, 10)
        }, 0, 0);

        var slotGrp = new GroupBox
        {
            Text = "กรอกผลรางวัล 12 ช่อง (เว้นว่างหรือ '-' หากไม่ระบุ)",
            Dock = DockStyle.Fill,
            Font = AppTheme.SectionFont,
            BackColor = AppTheme.CardBackground,
            Padding = new Padding(10),
            AutoSize = true
        };
        var flow = new FlowLayoutPanel { Dock = DockStyle.Fill, AutoSize = true, WrapContents = true };
        void AddSlot(string label, TextBox box)
        {
            var p = new FlowLayoutPanel { AutoSize = true, FlowDirection = FlowDirection.TopDown, Margin = new Padding(0, 0, 8, 6) };
            p.Controls.Add(new Label { Text = label, AutoSize = true, Font = AppTheme.BodyFont, ForeColor = AppTheme.TextMuted });
            p.Controls.Add(box);
            flow.Controls.Add(p);
        }

        AddSlot("2 บน", _t2Up);
        AddSlot("2 ล่าง", _t2Dn);
        AddSlot("3 บน", _t3Up);
        AddSlot("3 ล่าง 1", _t3Dn1);
        AddSlot("3 ล่าง 2", _t3Dn2);
        AddSlot("3 ล่าง 3", _t3Dn3);
        AddSlot("3 ล่าง 4", _t3Dn4);
        AddSlot("วิ่ง 2 (1)", _r21);
        AddSlot("วิ่ง 2 (2)", _r22);
        AddSlot("วิ่ง 3 (1)", _r31);
        AddSlot("วิ่ง 3 (2)", _r32);
        AddSlot("วิ่ง 3 (3)", _r33);

        slotGrp.Controls.Add(flow);
        root.Controls.Add(slotGrp, 0, 1);

        var btnBar = new FlowLayoutPanel { Dock = DockStyle.Fill, AutoSize = true, Padding = new Padding(0, 10, 0, 10) };
        var btnCalc = new Button { Text = "คำนวณรางวัล", Width = 120, Height = 32, BackColor = AppTheme.Primary, ForeColor = Color.White, FlatStyle = FlatStyle.Flat, Font = AppTheme.BoldFont };
        btnCalc.FlatAppearance.BorderSize = 0;
        btnCalc.Click += async (_, _) => await CalculateAsync();

        var btnMax = new Button { Text = "Max Case (Worst)", Width = 140, Height = 32, BackColor = AppTheme.Danger, ForeColor = Color.White, FlatStyle = FlatStyle.Flat, Font = AppTheme.BoldFont };
        btnMax.FlatAppearance.BorderSize = 0;
        btnMax.Click += async (_, _) => await LoadMaxCaseAsync();

        var btnExport = new Button { Text = "Export .xlsx", Width = 110, Height = 32, BackColor = AppTheme.Success, ForeColor = Color.White, FlatStyle = FlatStyle.Flat };
        btnExport.FlatAppearance.BorderSize = 0;
        btnExport.Click += async (_, _) => await ExportAsync();

        var btnPrint = new Button { Text = "พิมพ์รายงาน", Width = 100, Height = 32 };
        btnPrint.Click += (_, _) =>
        {
            if (_currentResult is not null) _printService.PrintPrizeSummary(_currentResult);
        };

        _lblStatus.AutoSize = true;
        _lblStatus.ForeColor = AppTheme.TextMuted;
        _lblStatus.Margin = new Padding(12, 8, 0, 0);

        btnBar.Controls.AddRange([btnCalc, btnMax, btnExport, btnPrint, _lblStatus]);
        root.Controls.Add(btnBar, 0, 2);

        GridHelper.ConfigureStandardGrid(_gridMatrix);
        GridHelper.AddTextColumn(_gridMatrix, "ModeName", "โหมด", 120);
        GridHelper.AddTextColumn(_gridMatrix, "TotalSell", "ยอดซื้อรวม", 115, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridMatrix, "WinKeep", "ยอดถูกรับ", 115, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridMatrix, "WinSend", "ยอดถูกส่ง", 115, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridMatrix, "TotalSend", "ยอดส่งทั้งหมด", 115, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridMatrix, "NetSend", "ยอดส่งสุทธิ", 115, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridMatrix, "TotalKeep", "ยอดรับทั้งหมด", 115, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridMatrix, "Profit", "กำไร", 115, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridMatrix, "NetProfitWithToadAdj", "กำไรสุทธิ (+โต๊ด)", 130, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        _gridMatrix.Dock = DockStyle.Fill;

        root.Controls.Add(_gridMatrix, 0, 3);
        Controls.Add(root);
    }

    public async Task LoadPeriodAsync(long periodId)
    {
        _periodId = periodId;
        var saved = await _repo.GetDrawResultsAsync(periodId);
        SetBoxes(saved);
        var result = await _workspace.CalculatePrizeSettlementAsync(periodId);
        BindResult(result);
    }

    private void SetBoxes(DrawResults r)
    {
        _t2Up.Text = r.TwoUp ?? "-";
        _t2Dn.Text = r.TwoDown ?? "-";
        _t3Up.Text = r.ThreeUp ?? "-";
        _t3Dn1.Text = r.ThreeDown1 ?? "-";
        _t3Dn2.Text = r.ThreeDown2 ?? "-";
        _t3Dn3.Text = r.ThreeDown3 ?? "-";
        _t3Dn4.Text = r.ThreeDown4 ?? "-";
        _r21.Text = r.RunTwo1 ?? "-";
        _r22.Text = r.RunTwo2 ?? "-";
        _r31.Text = r.RunThree1 ?? "-";
        _r32.Text = r.RunThree2 ?? "-";
        _r33.Text = r.RunThree3 ?? "-";
    }

    private async Task CalculateAsync()
    {
        _errorProvider.Clear();
        bool Valid(TextBox tb, int digits, out string val)
        {
            if (!InputValidator.TryValidatePrizeSlot(tb.Text, digits, out val, out string err))
            {
                _errorProvider.SetError(tb, err);
                return false;
            }
            return true;
        }

        if (!Valid(_t2Up, 2, out var s2u) || !Valid(_t2Dn, 2, out var s2d) ||
            !Valid(_t3Up, 3, out var s3u) || !Valid(_t3Dn1, 3, out var s3d1) ||
            !Valid(_t3Dn2, 3, out var s3d2) || !Valid(_t3Dn3, 3, out var s3d3) ||
            !Valid(_t3Dn4, 3, out var s3d4) || !Valid(_r21, 1, out var sr21) ||
            !Valid(_r22, 1, out var sr22) || !Valid(_r31, 1, out var sr31) ||
            !Valid(_r32, 1, out var sr32) || !Valid(_r33, 1, out var sr33))
            return;

        var results = new DrawResults(s2u, s2d, s3u, s3d1, s3d2, s3d3, s3d4, sr21, sr22, sr31, sr32, sr33);
        SetBoxes(results);
        var calc = await _workspace.CalculatePrizeSettlementAsync(_periodId, results);
        BindResult(calc);
    }

    private async Task LoadMaxCaseAsync()
    {
        var max = await _workspace.FindMaxCaseAsync(_periodId);
        SetBoxes(max);
        var calc = await _workspace.CalculatePrizeSettlementAsync(_periodId, max);
        BindResult(calc);
        _lblStatus.Text = "⚠ คำนวณกรณีเลวร้ายที่สุด (Max Case) แล้ว";
    }

    private void BindResult(PrizeSettlementResult result)
    {
        _currentResult = result;
        PrizeModeSummary[] modes = [result.OverallAllIn, result.OverallFormula1, result.OverallFormula2, result.OverallFormula3];
        _gridMatrix.DataSource = new BindingSource { DataSource = modes };
        _lblStatus.Text = $"✓ อัปเดตแล้ว | ยอดแปลงโต๊ด (U3): {result.ToadAdjustment:#,##0.00} บาท";
    }

    private async Task ExportAsync()
    {
        if (_currentResult is null) return;
        using var sfd = new SaveFileDialog
        {
            Filter = "Excel Workbook (*.xlsx)|*.xlsx",
            FileName = $"prize_rpt_{DateTime.Now:yyyyMMdd_HHmmss}.xlsx"
        };
        if (sfd.ShowDialog(this) != DialogResult.OK) return;

        await _exporter.ExportPrizeReportAsync(_currentResult, sfd.FileName);
        MessageBox.Show($"Export สำเร็จ:\n{sfd.FileName}", "สำเร็จ", MessageBoxButtons.OK, MessageBoxIcon.Information);
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) _errorProvider.Dispose();
        base.Dispose(disposing);
    }
}
