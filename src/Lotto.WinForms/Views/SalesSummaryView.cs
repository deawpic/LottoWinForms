using System.Drawing;
using System.Windows.Forms;
using Lotto.Application.Services;
using Lotto.Domain.Enums;
using Lotto.WinForms.Helpers;
using Lotto.WinForms.Theme;

namespace Lotto.WinForms.Views;

public sealed class SalesSummaryView : UserControl
{
    private readonly LottoWorkspaceService _workspace;
    private readonly FlowLayoutPanel _kpiPanel = new();
    private readonly TabControl _tabs = new();
    private readonly Dictionary<BetType, DataGridView> _grids = new();

    public SalesSummaryView(LottoWorkspaceService workspace)
    {
        _workspace = workspace;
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
            RowCount = 3
        };
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.Percent, 100));

        root.Controls.Add(new Label
        {
            Text = "3. สรุปยอดขายแยกตามประเภทและหมายเลข",
            Font = AppTheme.TitleFont,
            ForeColor = AppTheme.NavBackground,
            AutoSize = true,
            Margin = new Padding(0, 0, 0, 10)
        }, 0, 0);

        _kpiPanel.Dock = DockStyle.Fill;
        _kpiPanel.AutoSize = true;
        _kpiPanel.WrapContents = true;
        _kpiPanel.Margin = new Padding(0, 0, 0, 10);
        root.Controls.Add(_kpiPanel, 0, 1);

        _tabs.Dock = DockStyle.Fill;
        foreach (var bt in BetTypeExtensions.CutEligibleTypes)
        {
            var tab = new TabPage(bt.ToThaiLabel()) { BackColor = AppTheme.CardBackground };
            var grid = new DataGridView { Dock = DockStyle.Fill };
            GridHelper.ConfigureStandardGrid(grid);
            GridHelper.AddTextColumn(grid, "NumberText", "เลข", 100, DataGridViewContentAlignment.MiddleCenter);
            GridHelper.AddTextColumn(grid, "TotalSell", "ยอดขายรวม (บาท)", 180, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
            _grids[bt] = grid;
            tab.Controls.Add(grid);
            _tabs.TabPages.Add(tab);
        }

        root.Controls.Add(_tabs, 0, 2);
        Controls.Add(root);
    }

    public async Task LoadPeriodAsync(long periodId)
    {
        var snap = await _workspace.GetSalesSummaryAsync(periodId);

        _kpiPanel.Controls.Clear();
        AddKpi("2 ตัวบน", snap.TotalTwoUp, AppTheme.Primary);
        AddKpi("2 ตัวล่าง", snap.TotalTwoDown, AppTheme.Primary);
        AddKpi("3 ตัวบน", snap.TotalThreeUp, AppTheme.Success);
        AddKpi("3 ตัวล่าง", snap.TotalThreeDown, AppTheme.Success);
        AddKpi("วิ่ง 2 ตัว", snap.TotalRunTwo, AppTheme.Warning);
        AddKpi("วิ่ง 3 ตัว", snap.TotalRunThree, AppTheme.Warning);
        AddKpi("แปลงโต๊ด (U3)", snap.TotalToadAdjustment, snap.TotalToadAdjustment < 0 ? AppTheme.Danger : AppTheme.TextMuted);
        AddKpi("ยอดขายรวมสุทธิ", snap.GrandTotal, AppTheme.NavBackground);

        foreach (var bt in BetTypeExtensions.CutEligibleTypes)
            _grids[bt].DataSource = new BindingSource { DataSource = snap.ByType[bt].ToList() };
    }

    private void AddKpi(string label, decimal value, Color accent)
    {
        var card = new TableLayoutPanel
        {
            AutoSize = true,
            AutoSizeMode = AutoSizeMode.GrowAndShrink,
            MinimumSize = new Size(175, 0),
            ColumnCount = 1,
            RowCount = 2,
            BackColor = AppTheme.CardBackground,
            BorderStyle = BorderStyle.FixedSingle,
            Margin = new Padding(0, 0, 8, 8),
            Padding = new Padding(12, 8, 12, 8)
        };
        card.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        card.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        card.Controls.Add(new Label
        {
            Text = label,
            AutoSize = true,
            Font = AppTheme.BodyFont,
            ForeColor = AppTheme.TextMuted,
            Margin = new Padding(0, 0, 0, 4)
        }, 0, 0);
        card.Controls.Add(new Label
        {
            Text = value.ToString("#,##0.##"),
            AutoSize = true,
            Font = new Font("Segoe UI", 15.5f, FontStyle.Bold),
            ForeColor = accent,
            Margin = new Padding(0)
        }, 0, 1);
        _kpiPanel.Controls.Add(card);
    }
}
