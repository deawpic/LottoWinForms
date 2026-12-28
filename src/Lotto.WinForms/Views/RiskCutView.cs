using System.Drawing;
using System.Windows.Forms;
using Lotto.Application.Interfaces;
using Lotto.Application.Services;
using Lotto.Domain.Enums;
using Lotto.Domain.Services;
using Lotto.WinForms.Helpers;
using Lotto.WinForms.Theme;
using ScottPlot.WinForms;

namespace Lotto.WinForms.Views;

/// <summary>
/// Reusable risk-cut analysis view for all 6 bet types (NUM2, NUM2D, NUM3, NUM3D, NUM1-2, NUM1-3).
/// </summary>
public sealed class RiskCutView : UserControl
{
    private readonly LottoWorkspaceService _workspace;
    private readonly IExcelExporter _exporter;
    private readonly IReportPrintService _printService;
    private readonly Label _lblTitle = new();
    private readonly NumericUpDown _numRank = new();
    private readonly FlowLayoutPanel _kpiPanel = new();
    private readonly DataGridView _gridCalc = new();
    private readonly DataGridView _gridRpt = new();
    private readonly FormsPlot _plot = new();
    private readonly Label _lblStatus = new();
    private readonly Button _btnCalc = new();
    private readonly Button _btnExport = new();
    private readonly Button _btnPrint = new();

    private long _periodId;
    private BetType _betType = BetType.TwoUp;
    private RiskCutReport? _currentReport;
    private bool _loading;

    public RiskCutView(LottoWorkspaceService workspace, IExcelExporter exporter, IReportPrintService printService)
    {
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

        _lblTitle.Font = AppTheme.TitleFont;
        _lblTitle.ForeColor = AppTheme.NavBackground;
        _lblTitle.AutoSize = true;
        _lblTitle.Margin = new Padding(0, 0, 0, 8);
        root.Controls.Add(_lblTitle, 0, 0);

        // Toolbar
        var bar = new FlowLayoutPanel
        {
            Dock = DockStyle.Fill,
            AutoSize = true,
            BackColor = AppTheme.CardBackground,
            Padding = new Padding(10),
            Margin = new Padding(0, 0, 0, 8)
        };
        bar.Controls.Add(new Label { Text = "Rank (จุดตัด):", AutoSize = true, Font = AppTheme.BoldFont, Margin = new Padding(0, 6, 4, 0) });
        _numRank.Minimum = 1;
        _numRank.Maximum = 1000;
        _numRank.Width = 85;
        _numRank.Font = new Font("Segoe UI", 10.5f, FontStyle.Bold);
        _numRank.ValueChanged += async (_, _) =>
        {
            if (!_loading) await RecalculateAsync((int)_numRank.Value);
        };
        bar.Controls.Add(_numRank);

        _btnCalc.Text = "คำนวณใหม่";
        _btnCalc.Width = 100;
        _btnCalc.Height = 30;
        _btnCalc.BackColor = AppTheme.Primary;
        _btnCalc.ForeColor = Color.White;
        _btnCalc.FlatStyle = FlatStyle.Flat;
        _btnCalc.FlatAppearance.BorderSize = 0;
        _btnCalc.Margin = new Padding(8, 0, 4, 0);
        _btnCalc.Click += async (_, _) => await RecalculateAsync((int)_numRank.Value);
        bar.Controls.Add(_btnCalc);

        _btnExport.Text = "Export .xlsx";
        _btnExport.Width = 110;
        _btnExport.Height = 30;
        _btnExport.BackColor = AppTheme.Success;
        _btnExport.ForeColor = Color.White;
        _btnExport.FlatStyle = FlatStyle.Flat;
        _btnExport.FlatAppearance.BorderSize = 0;
        _btnExport.Click += async (_, _) => await ExportAsync();
        bar.Controls.Add(_btnExport);

        _btnPrint.Text = "พิมพ์รายงาน";
        _btnPrint.Width = 100;
        _btnPrint.Height = 30;
        _btnPrint.Click += (_, _) =>
        {
            if (_currentReport is not null) _printService.PrintRiskCutSummary(_currentReport);
        };
        bar.Controls.Add(_btnPrint);

        _lblStatus.AutoSize = true;
        _lblStatus.ForeColor = AppTheme.TextMuted;
        _lblStatus.Margin = new Padding(12, 6, 0, 0);
        bar.Controls.Add(_lblStatus);

        root.Controls.Add(bar, 0, 1);

        _kpiPanel.Dock = DockStyle.Fill;
        _kpiPanel.AutoSize = true;
        _kpiPanel.WrapContents = true;
        _kpiPanel.Margin = new Padding(0, 0, 0, 8);
        root.Controls.Add(_kpiPanel, 0, 2);

        // Tabs: Table / Chart / Report (owner-drawn for crisp active/inactive contrast)
        var tabs = new TabControl
        {
            Dock = DockStyle.Fill,
            DrawMode = TabDrawMode.OwnerDrawFixed,
            SizeMode = TabSizeMode.Fixed,
            ItemSize = new Size(230, 42),
            Padding = new Point(12, 6),
            Font = AppTheme.BoldFont
        };
        tabs.DrawItem += (_, e) =>
        {
            var page = tabs.TabPages[e.Index];
            bool selected = e.Index == tabs.SelectedIndex;
            var bg = selected ? AppTheme.Primary : Color.FromArgb(226, 232, 240);
            var fg = selected ? Color.White : AppTheme.TextPrimary;

            using var bgBrush = new SolidBrush(bg);
            e.Graphics.FillRectangle(bgBrush, e.Bounds);

            if (!selected)
            {
                using var borderPen = new Pen(AppTheme.BorderSubtle);
                e.Graphics.DrawRectangle(borderPen, e.Bounds.X, e.Bounds.Y, e.Bounds.Width - 1, e.Bounds.Height - 1);
            }

            TextRenderer.DrawText(
                e.Graphics,
                page.Text,
                selected ? AppTheme.BoldFont : AppTheme.BodyFont,
                e.Bounds,
                fg,
                TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis);
        };

        var tabCalc = new TabPage("ตารางคำนวณตัดส่ง") { BackColor = AppTheme.CardBackground };
        GridHelper.ConfigureStandardGrid(_gridCalc);
        GridHelper.AddTextColumn(_gridCalc, "Rank", "อันดับ", 60, DataGridViewContentAlignment.MiddleRight);
        GridHelper.AddTextColumn(_gridCalc, "NumberText", "เลข", 65, DataGridViewContentAlignment.MiddleCenter);
        GridHelper.AddTextColumn(_gridCalc, "Sell", "ยอดซื้อ", 90, DataGridViewContentAlignment.MiddleRight, "#,##0.##");
        GridHelper.AddTextColumn(_gridCalc, "EffectiveRate", "เรทจ่าย", 75, DataGridViewContentAlignment.MiddleRight, "#,##0.##");
        GridHelper.AddTextColumn(_gridCalc, "Product", "ยอดจ่ายเต็ม", 100, DataGridViewContentAlignment.MiddleRight, "#,##0.##");
        GridHelper.AddTextColumn(_gridCalc, "KeepF1", "รับ F1", 78, DataGridViewContentAlignment.MiddleRight, "#,##0");
        GridHelper.AddTextColumn(_gridCalc, "SendF1", "ส่ง F1", 78, DataGridViewContentAlignment.MiddleRight, "#,##0");
        GridHelper.AddTextColumn(_gridCalc, "IncomeF1", "กำไร F1", 95, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridCalc, "KeepF2", "รับ F2", 78, DataGridViewContentAlignment.MiddleRight, "#,##0");
        GridHelper.AddTextColumn(_gridCalc, "SendF2", "ส่ง F2", 78, DataGridViewContentAlignment.MiddleRight, "#,##0");
        GridHelper.AddTextColumn(_gridCalc, "IncomeF2", "กำไร F2", 95, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridCalc, "KeepF3", "รับ F3", 78, DataGridViewContentAlignment.MiddleRight, "#,##0");
        GridHelper.AddTextColumn(_gridCalc, "SendF3", "ส่ง F3", 78, DataGridViewContentAlignment.MiddleRight, "#,##0");
        GridHelper.AddTextColumn(_gridCalc, "IncomeF3", "กำไร F3", 95, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        _gridCalc.Dock = DockStyle.Fill;
        tabCalc.Controls.Add(_gridCalc);
        tabs.TabPages.Add(tabCalc);

        var tabChart = new TabPage("กราฟ Income's Analysis") { BackColor = AppTheme.CardBackground };
        _plot.Dock = DockStyle.Fill;
        tabChart.Controls.Add(_plot);
        tabs.TabPages.Add(tabChart);

        var tabRpt = new TabPage("รายงานตัดส่ง (RPTNUM)") { BackColor = AppTheme.CardBackground };
        GridHelper.ConfigureStandardGrid(_gridRpt);
        GridHelper.AddTextColumn(_gridRpt, "Rank", "ลำดับ", 65, DataGridViewContentAlignment.MiddleRight);
        GridHelper.AddTextColumn(_gridRpt, "NumberText", "เลข", 75, DataGridViewContentAlignment.MiddleCenter);
        GridHelper.AddTextColumn(_gridRpt, "Sell", "ยอดซื้อ", 100, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_gridRpt, "F1Pair", "สูตร 1 (รับ/ส่ง)", 130, DataGridViewContentAlignment.MiddleCenter);
        GridHelper.AddTextColumn(_gridRpt, "F2Pair", "สูตร 2 (รับ/ส่ง)", 130, DataGridViewContentAlignment.MiddleCenter);
        GridHelper.AddTextColumn(_gridRpt, "F3Pair", "สูตร 3 (รับ/ส่ง)", 130, DataGridViewContentAlignment.MiddleCenter);
        _gridRpt.Dock = DockStyle.Fill;
        tabRpt.Controls.Add(_gridRpt);
        tabs.TabPages.Add(tabRpt);

        root.Controls.Add(tabs, 0, 3);
        Controls.Add(root);
    }

    public async Task LoadAsync(long periodId, BetType betType)
    {
        _periodId = periodId;
        _betType = betType;
        _lblTitle.Text = $"วิเคราะห์ตัดส่ง: {betType.ToThaiLabel()}";
        _loading = true;
        try
        {
            _numRank.Maximum = betType.NumberSpaceSize();
            var (report, _) = await _workspace.CalculateRiskCutAsync(periodId, betType);
            _numRank.Value = Math.Clamp(report.Rank, 1, (int)_numRank.Maximum);
            BindReport(report);
        }
        finally
        {
            _loading = false;
        }
    }

    private async Task RecalculateAsync(int rank)
    {
        try
        {
            Cursor = Cursors.WaitCursor;
            _btnCalc.Enabled = false;
            var (report, _) = await _workspace.CalculateRiskCutAsync(_periodId, _betType, rankOverride: rank);
            BindReport(report);
        }
        catch (Exception ex)
        {
            _lblStatus.Text = $"เกิดข้อผิดพลาด: {ex.Message}";
        }
        finally
        {
            _btnCalc.Enabled = true;
            Cursor = Cursors.Default;
        }
    }

    private void BindReport(RiskCutReport report)
    {
        _currentReport = report;
        _lblStatus.Text = $"ยอดซื้อรวม {report.TotalSell:#,##0.00} | Base Rate {report.BaseRate} | Toad Adj {report.ToadAdjustment:#,##0.00}";

        _kpiPanel.Controls.Clear();
        AddFormulaCard("สูตร 1 (F.1)", report.Formula1, AppTheme.Formula1Color);
        AddFormulaCard("สูตร 2 (F.2)", report.Formula2, AppTheme.Formula2Color);
        AddFormulaCard("สูตร 3 (F.3)", report.Formula3, AppTheme.Formula3Color);

        _gridCalc.DataSource = new BindingSource { DataSource = report.Rows.ToList() };

        var rptRows = report.Rows.Select(static r => new RptRow(
            r.Rank,
            r.NumberText,
            r.Sell,
            $"{r.KeepF1:#,##0} / {r.SendF1:#,##0}",
            $"{r.KeepF2:#,##0} / {r.SendF2:#,##0}",
            $"{r.KeepF3:#,##0} / {r.SendF3:#,##0}")).ToList();
        _gridRpt.DataSource = new BindingSource { DataSource = rptRows };

        RenderChart(report);
    }

    private void AddFormulaCard(string title, FormulaResult f, Color accent)
    {
        var card = new TableLayoutPanel
        {
            AutoSize = true,
            AutoSizeMode = AutoSizeMode.GrowAndShrink,
            MinimumSize = new Size(340, 0),
            ColumnCount = 1,
            RowCount = 3,
            BackColor = AppTheme.CardBackground,
            BorderStyle = BorderStyle.FixedSingle,
            Margin = new Padding(0, 0, 10, 6),
            Padding = new Padding(12, 10, 12, 10)
        };
        card.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        card.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        card.RowStyles.Add(new RowStyle(SizeType.AutoSize));

        card.Controls.Add(new Label
        {
            Text = $"{title}   |   Cut Limit: {f.CutLimit:#,##0.00}",
            AutoSize = true,
            Font = AppTheme.BoldFont,
            ForeColor = accent,
            Margin = new Padding(0, 0, 0, 6)
        }, 0, 0);

        card.Controls.Add(new Label
        {
            Text = $"รับรวม: {f.TotalKeep:#,##0}   |   ส่งรวม: {f.TotalSend:#,##0}",
            AutoSize = true,
            Font = AppTheme.BodyFont,
            ForeColor = AppTheme.TextPrimary,
            Margin = new Padding(0, 0, 0, 4)
        }, 0, 1);

        card.Controls.Add(new Label
        {
            Text = $"กำไร Min: {f.MinIncomeWithAdj:#,##0.00}   |   Max: {f.MaxIncomeWithAdj:#,##0.00}",
            AutoSize = true,
            Font = AppTheme.BodyFont,
            ForeColor = f.MinIncomeWithAdj < 0 ? AppTheme.Danger : AppTheme.Success,
            Margin = new Padding(0)
        }, 0, 2);

        _kpiPanel.Controls.Add(card);
    }

    private void RenderChart(RiskCutReport report)
    {
        _plot.Plot.Clear();
        string chartTitle = $"Income's Analysis — {report.BetType.ToThaiLabel()} (Rank={report.Rank})";
        string chartFont = ScottPlot.Fonts.Detect(chartTitle);
        _plot.Plot.Font.Set(chartFont);
        _plot.Plot.Title(chartTitle, 16);
        _plot.Plot.YLabel("กำไร / ขาดทุน (บาท)");
        _plot.Plot.Axes.Title.Label.FontName = chartFont;
        _plot.Plot.Axes.Left.Label.FontName = chartFont;
        _plot.Plot.Axes.Bottom.Label.FontName = chartFont;
        _plot.Plot.Legend.FontName = chartFont;

        if (report.Combinations.Count > 0)
        {
            // NUM1-2 (45 pairs) / NUM1-3 (120 triples)
            double[] xs = Enumerable.Range(1, report.Combinations.Count).Select(static i => (double)i).ToArray();
            double[] f1 = report.Combinations.Select(static c => (double)c.IncomeF1).ToArray();
            double[] f2 = report.Combinations.Select(static c => (double)c.IncomeF2).ToArray();
            double[] f3 = report.Combinations.Select(static c => (double)c.IncomeF3).ToArray();

            var s1 = _plot.Plot.Add.Scatter(xs, f1);
            s1.LegendText = "Formula 1"; s1.Color = ScottPlot.Color.FromColor(AppTheme.Formula1Color); s1.MarkerSize = 0; s1.LineWidth = 2;
            var s2 = _plot.Plot.Add.Scatter(xs, f2);
            s2.LegendText = "Formula 2"; s2.Color = ScottPlot.Color.FromColor(AppTheme.Formula2Color); s2.MarkerSize = 0; s2.LineWidth = 2;
            var s3 = _plot.Plot.Add.Scatter(xs, f3);
            s3.LegendText = "Formula 3"; s3.Color = ScottPlot.Color.FromColor(AppTheme.Formula3Color); s3.MarkerSize = 0; s3.LineWidth = 2;
            _plot.Plot.XLabel($"Winning Combination Index (1..{report.Combinations.Count})");
        }
        else
        {
            double[] xs = report.Rows.Select(static r => (double)r.Rank).ToArray();
            double[] f1 = report.Rows.Select(static r => (double)r.IncomeF1).ToArray();
            double[] f2 = report.Rows.Select(static r => (double)r.IncomeF2).ToArray();
            double[] f3 = report.Rows.Select(static r => (double)r.IncomeF3).ToArray();

            var s1 = _plot.Plot.Add.Scatter(xs, f1);
            s1.LegendText = report.BetType == BetType.ThreeDown ? "F1 Min" : "Formula 1";
            s1.Color = ScottPlot.Color.FromColor(AppTheme.Formula1Color); s1.MarkerSize = 0; s1.LineWidth = 2;

            var s2 = _plot.Plot.Add.Scatter(xs, f2);
            s2.LegendText = report.BetType == BetType.ThreeDown ? "F2 Min" : "Formula 2";
            s2.Color = ScottPlot.Color.FromColor(AppTheme.Formula2Color); s2.MarkerSize = 0; s2.LineWidth = 2;

            var s3 = _plot.Plot.Add.Scatter(xs, f3);
            s3.LegendText = report.BetType == BetType.ThreeDown ? "F3 Min" : "Formula 3";
            s3.Color = ScottPlot.Color.FromColor(AppTheme.Formula3Color); s3.MarkerSize = 0; s3.LineWidth = 2;

            if (report.BetType == BetType.ThreeDown)
            {
                double[] mx1 = report.Rows.Select(static r => (double)r.MaxIncomeF1).ToArray();
                double[] mx2 = report.Rows.Select(static r => (double)r.MaxIncomeF2).ToArray();
                double[] mx3 = report.Rows.Select(static r => (double)r.MaxIncomeF3).ToArray();

                var m1 = _plot.Plot.Add.Scatter(xs, mx1);
                m1.LegendText = "F1 Max"; m1.Color = ScottPlot.Color.FromColor(AppTheme.Formula1Color); m1.MarkerSize = 0; m1.LinePattern = ScottPlot.LinePattern.Dashed;
                var m2 = _plot.Plot.Add.Scatter(xs, mx2);
                m2.LegendText = "F2 Max"; m2.Color = ScottPlot.Color.FromColor(AppTheme.Formula2Color); m2.MarkerSize = 0; m2.LinePattern = ScottPlot.LinePattern.Dashed;
                var m3 = _plot.Plot.Add.Scatter(xs, mx3);
                m3.LegendText = "F3 Max"; m3.Color = ScottPlot.Color.FromColor(AppTheme.Formula3Color); m3.MarkerSize = 0; m3.LinePattern = ScottPlot.LinePattern.Dashed;
            }

            _plot.Plot.XLabel($"Sorted Rank (1..{report.Rows.Count})");
        }

        _plot.Plot.ShowLegend(ScottPlot.Alignment.UpperLeft);
        _plot.Plot.Axes.AutoScale();
        _plot.Refresh();
    }

    private async Task ExportAsync()
    {
        if (_currentReport is null) return;
        using var sfd = new SaveFileDialog
        {
            Filter = "Excel Workbook (*.xlsx)|*.xlsx",
            FileName = $"cut_{_currentReport.BetType.ToDbCode()}_{DateTime.Now:yyyyMMdd_HHmmss}.xlsx"
        };
        if (sfd.ShowDialog(this) != DialogResult.OK) return;

        try
        {
            _btnExport.Enabled = false;
            Cursor = Cursors.WaitCursor;
            await _exporter.ExportCutReportAsync(_currentReport, sfd.FileName);
            MessageBox.Show($"Export สำเร็จ:\n{sfd.FileName}", "สำเร็จ", MessageBoxButtons.OK, MessageBoxIcon.Information);
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Export ล้มเหลว: {ex.Message}", "ข้อผิดพลาด", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
        finally
        {
            _btnExport.Enabled = true;
            Cursor = Cursors.Default;
        }
    }

    private sealed record RptRow(int Rank, string NumberText, decimal Sell, string F1Pair, string F2Pair, string F3Pair);
}
