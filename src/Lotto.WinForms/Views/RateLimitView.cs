using System.Drawing;
using System.Globalization;
using System.Windows.Forms;
using Lotto.Application.Interfaces;
using Lotto.Application.Validators;
using Lotto.Domain.Entities;
using Lotto.Domain.Enums;
using Lotto.Domain.Services;
using Lotto.Domain.ValueObjects;
using Lotto.WinForms.Helpers;
using Lotto.WinForms.Theme;

namespace Lotto.WinForms.Views;

public sealed class RateLimitView : UserControl
{
    private readonly ILottoRepository _repo;
    private readonly ErrorProvider _errorProvider = new();
    private readonly Dictionary<BetType, TextBox> _rateBoxes = new();
    private readonly DataGridView _grid2 = new();
    private readonly DataGridView _grid3 = new();
    private readonly TextBox _txtLim2Num = new() { Width = 70, MaxLength = 2 };
    private readonly TextBox _txtLim2Mul = new() { Width = 70, Text = "0.5" };
    private readonly TextBox _txtLim3Num = new() { Width = 70, MaxLength = 3 };
    private readonly TextBox _txtLim3Mul = new() { Width = 70, Text = "0.5" };
    private readonly Button _btnSaveRates = new();
    private readonly Label _lblStatus = new();
    private long _periodId;

    public RateLimitView(ILottoRepository repo)
    {
        _repo = repo;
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
            ColumnCount = 2,
            RowCount = 3
        };
        root.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50));
        root.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50));
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.Percent, 100));

        var lblTitle = new Label
        {
            Text = "1. อัตราจ่ายปกติ และตารางเลขอั้น (2 ตัว / 3 ตัว)",
            Font = AppTheme.TitleFont,
            ForeColor = AppTheme.NavBackground,
            AutoSize = true,
            Margin = new Padding(0, 0, 0, 10)
        };
        root.SetColumnSpan(lblTitle, 2);
        root.Controls.Add(lblTitle, 0, 0);

        // Base rates card
        var rateGroup = new GroupBox
        {
            Text = "อัตราจ่ายปกติ (บาทละ ...)",
            Dock = DockStyle.Fill,
            Font = AppTheme.SectionFont,
            BackColor = AppTheme.CardBackground,
            Padding = new Padding(12),
            AutoSize = true
        };
        var rateFlow = new FlowLayoutPanel { Dock = DockStyle.Fill, AutoSize = true, WrapContents = true };
        BetType[] rateTypes =
        [
            BetType.TwoUp, BetType.TwoDown, BetType.ThreeUp, BetType.ThreeDown,
            BetType.RunTwo, BetType.RunThree, BetType.ThreeToad
        ];
        foreach (var bt in rateTypes)
        {
            var panel = new FlowLayoutPanel { AutoSize = true, Margin = new Padding(0, 4, 16, 4) };
            panel.Controls.Add(new Label { Text = bt.ToThaiLabel() + ":", AutoSize = true, Font = AppTheme.BodyFont, Margin = new Padding(0, 6, 4, 0) });
            var tb = new TextBox { Width = 72, Font = AppTheme.BodyFont, TextAlign = HorizontalAlignment.Right, AccessibleName = bt.ToThaiLabel() };
            GridHelper.WireFocusHighlight(tb);
            _rateBoxes[bt] = tb;
            panel.Controls.Add(tb);
            rateFlow.Controls.Add(panel);
        }

        _btnSaveRates.Text = "บันทึกอัตราจ่าย";
        _btnSaveRates.Width = 130;
        _btnSaveRates.Height = 32;
        _btnSaveRates.BackColor = AppTheme.Primary;
        _btnSaveRates.ForeColor = Color.White;
        _btnSaveRates.FlatStyle = FlatStyle.Flat;
        _btnSaveRates.FlatAppearance.BorderSize = 0;
        _btnSaveRates.Font = AppTheme.BoldFont;
        _btnSaveRates.Click += async (_, _) => await SaveRatesAsync();
        rateFlow.Controls.Add(_btnSaveRates);

        _lblStatus.AutoSize = true;
        _lblStatus.ForeColor = AppTheme.Success;
        _lblStatus.Font = AppTheme.BodyFont;
        _lblStatus.Margin = new Padding(12, 8, 0, 0);
        rateFlow.Controls.Add(_lblStatus);

        rateGroup.Controls.Add(rateFlow);
        root.SetColumnSpan(rateGroup, 2);
        root.Controls.Add(rateGroup, 0, 1);

        // Limits 2-digit & 3-digit
        root.Controls.Add(BuildLimitPanel("เลขอั้น 2 ตัว (เช่น 05 = 0.5)", _grid2, _txtLim2Num, _txtLim2Mul, 2), 0, 2);
        root.Controls.Add(BuildLimitPanel("เลขอั้น 3 ตัว (เช่น 459 = 0.5)", _grid3, _txtLim3Num, _txtLim3Mul, 3), 1, 2);

        Controls.Add(root);
    }

    private GroupBox BuildLimitPanel(string title, DataGridView grid, TextBox txtNum, TextBox txtMul, int digitLength)
    {
        var grp = new GroupBox
        {
            Text = title,
            Dock = DockStyle.Fill,
            Font = AppTheme.SectionFont,
            BackColor = AppTheme.CardBackground,
            Padding = new Padding(10),
            Margin = new Padding(0, 10, digitLength == 2 ? 8 : 0, 0)
        };

        var panel = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 1, RowCount = 2 };
        panel.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        panel.RowStyles.Add(new RowStyle(SizeType.Percent, 100));

        var bar = new FlowLayoutPanel { Dock = DockStyle.Fill, AutoSize = true, Margin = new Padding(0, 0, 0, 6) };
        bar.Controls.Add(new Label { Text = "เลข:", AutoSize = true, Font = AppTheme.BodyFont, Margin = new Padding(0, 6, 2, 0) });
        GridHelper.WireFocusHighlight(txtNum);
        bar.Controls.Add(txtNum);
        bar.Controls.Add(new Label { Text = "ตัวคูณ (0–1):", AutoSize = true, Font = AppTheme.BodyFont, Margin = new Padding(8, 6, 2, 0) });
        GridHelper.WireFocusHighlight(txtMul);
        bar.Controls.Add(txtMul);

        var btnAdd = new Button { Text = "เพิ่ม/แก้", Width = 80, Height = 28, BackColor = AppTheme.Success, ForeColor = Color.White, FlatStyle = FlatStyle.Flat, Font = AppTheme.BodyFont };
        btnAdd.FlatAppearance.BorderSize = 0;
        btnAdd.Click += async (_, _) => await AddLimitAsync(digitLength, txtNum, txtMul);
        bar.Controls.Add(btnAdd);

        var btnDel = new Button { Text = "ลบที่เลือก", Width = 86, Height = 28, BackColor = AppTheme.Danger, ForeColor = Color.White, FlatStyle = FlatStyle.Flat, Font = AppTheme.BodyFont };
        btnDel.FlatAppearance.BorderSize = 0;
        btnDel.Click += async (_, _) => await DeleteSelectedLimitAsync(digitLength, grid);
        bar.Controls.Add(btnDel);

        GridHelper.ConfigureStandardGrid(grid);
        GridHelper.AddTextColumn(grid, "NumberText", "เลข", 100, DataGridViewContentAlignment.MiddleCenter);
        GridHelper.AddTextColumn(grid, "Multiplier", "ตัวคูณจ่าย", 110, DataGridViewContentAlignment.MiddleRight, "0.00");
        GridHelper.AddTextColumn(grid, "EffectivePercent", "จ่าย %", 100, DataGridViewContentAlignment.MiddleRight, "0.##'%'");
        grid.Dock = DockStyle.Fill;

        panel.Controls.Add(bar, 0, 0);
        panel.Controls.Add(grid, 0, 1);
        grp.Controls.Add(panel);
        return grp;
    }

    public async Task LoadPeriodAsync(long periodId)
    {
        _periodId = periodId;
        _errorProvider.Clear();
        _lblStatus.Text = string.Empty;

        var rates = await _repo.GetPayoutRatesAsync(periodId);
        foreach (var kv in _rateBoxes)
            kv.Value.Text = (rates.TryGetValue(kv.Key, out var r) ? r : PayoutCalculator.DefaultBaseRates[kv.Key]).ToString(CultureInfo.InvariantCulture);

        await ReloadLimitsAsync(2);
        await ReloadLimitsAsync(3);
    }

    private async Task ReloadLimitsAsync(int digitLength)
    {
        var items = await _repo.GetNumberLimitsAsync(_periodId, digitLength);
        var rows = items.Select(static x => new LimitDisplayRow(x.NumberText, x.Multiplier, x.Multiplier * 100m)).ToList();
        var grid = digitLength == 2 ? _grid2 : _grid3;
        grid.DataSource = new BindingSource { DataSource = rows };
    }

    private async Task SaveRatesAsync()
    {
        try
        {
            _btnSaveRates.Enabled = false;
            _errorProvider.Clear();
            var dict = new Dictionary<BetType, int>();
            foreach (var kv in _rateBoxes)
            {
                if (!InputValidator.TryParseBaseRate(kv.Value.Text, out int val, out string err))
                {
                    _errorProvider.SetError(kv.Value, err);
                    return;
                }
                dict[kv.Key] = val;
            }

            await _repo.SavePayoutRatesAsync(_periodId, dict);
            _lblStatus.ForeColor = AppTheme.Success;
            _lblStatus.Text = $"✓ บันทึกอัตราจ่ายสำเร็จ ({DateTime.Now:HH:mm:ss})";
        }
        catch (Exception ex)
        {
            _lblStatus.ForeColor = AppTheme.Danger;
            _lblStatus.Text = $"เกิดข้อผิดพลาด: {ex.Message}";
        }
        finally
        {
            _btnSaveRates.Enabled = true;
        }
    }

    private async Task AddLimitAsync(int digitLength, TextBox txtNum, TextBox txtMul)
    {
        try
        {
            _errorProvider.SetError(txtNum, string.Empty);
            _errorProvider.SetError(txtMul, string.Empty);

            if (!LotteryNumber.TryParse(txtNum.Text, digitLength, out var num, out string numErr))
            {
                _errorProvider.SetError(txtNum, numErr);
                return;
            }
            if (!InputValidator.TryParseMultiplier(txtMul.Text, out decimal mul, out string mulErr))
            {
                _errorProvider.SetError(txtMul, mulErr);
                return;
            }

            await _repo.UpsertNumberLimitAsync(_periodId, digitLength, num.Value, mul);
            await ReloadLimitsAsync(digitLength);
            txtNum.Clear();
            txtNum.Focus();
            _lblStatus.ForeColor = AppTheme.Success;
            _lblStatus.Text = $"✓ บันทึกเลขอั้น {num.Value} = {mul:0.00}";
        }
        catch (Exception ex)
        {
            _lblStatus.ForeColor = AppTheme.Danger;
            _lblStatus.Text = $"เกิดข้อผิดพลาด: {ex.Message}";
        }
    }

    private async Task DeleteSelectedLimitAsync(int digitLength, DataGridView grid)
    {
        if (grid.CurrentRow?.DataBoundItem is not LimitDisplayRow row) return;
        try
        {
            await _repo.DeleteNumberLimitAsync(_periodId, digitLength, row.NumberText);
            await ReloadLimitsAsync(digitLength);
            _lblStatus.ForeColor = AppTheme.Success;
            _lblStatus.Text = $"✓ ลบเลขอั้น {row.NumberText} แล้ว";
        }
        catch (Exception ex)
        {
            _lblStatus.ForeColor = AppTheme.Danger;
            _lblStatus.Text = $"เกิดข้อผิดพลาด: {ex.Message}";
        }
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) _errorProvider.Dispose();
        base.Dispose(disposing);
    }

    private sealed record LimitDisplayRow(string NumberText, decimal Multiplier, decimal EffectivePercent);
}
