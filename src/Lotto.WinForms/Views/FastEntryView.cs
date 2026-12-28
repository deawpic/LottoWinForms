using System.Drawing;
using System.Windows.Forms;
using Lotto.Application.Interfaces;
using Lotto.Application.Services;
using Lotto.Domain.Entities;
using Lotto.Domain.Enums;
using Lotto.WinForms.Helpers;
using Lotto.WinForms.Theme;

namespace Lotto.WinForms.Views;

/// <summary>
/// Keyboard-first FSELL replacement with yellow active-field highlight and Enter-to-next/submit.
/// </summary>
public sealed class FastEntryView : UserControl
{
    private readonly ILottoRepository _repo;
    private readonly BetEntryService _betEntryService;
    private readonly ErrorProvider _errorProvider = new();
    private readonly ComboBox _cmbCustomer = new();
    private readonly Label _lblFeedback = new();
    private readonly DataGridView _gridRecent = new();
    private readonly Button _btnUndo = new();
    private long _periodId;
    private bool _busy;

    public event EventHandler? BetsChanged;

    public FastEntryView(ILottoRepository repo, BetEntryService betEntryService)
    {
        _repo = repo;
        _betEntryService = betEntryService;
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
            RowCount = 5
        };
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.Percent, 100));

        root.Controls.Add(new Label
        {
            Text = "2.1 กรอกโพยด่วน (Keyboard-first — กด Enter ขยับช่องถัดไป และบันทึกอัตโนมัติ)",
            Font = AppTheme.TitleFont,
            ForeColor = AppTheme.NavBackground,
            AutoSize = true,
            Margin = new Padding(0, 0, 0, 10)
        }, 0, 0);

        // Customer bar
        var custBar = new FlowLayoutPanel
        {
            Dock = DockStyle.Fill,
            AutoSize = true,
            BackColor = AppTheme.CardBackground,
            Padding = new Padding(12),
            Margin = new Padding(0, 0, 0, 10)
        };
        custBar.Controls.Add(new Label { Text = "ชื่อลูกค้า:", Font = AppTheme.SectionFont, AutoSize = true, Margin = new Padding(0, 6, 8, 0) });
        _cmbCustomer.Width = 260;
        _cmbCustomer.Font = new Font("Segoe UI", 11f, FontStyle.Bold);
        _cmbCustomer.DropDownStyle = ComboBoxStyle.DropDown;
        _cmbCustomer.AutoCompleteMode = AutoCompleteMode.SuggestAppend;
        _cmbCustomer.AutoCompleteSource = AutoCompleteSource.ListItems;
        _cmbCustomer.AccessibleName = "ชื่อลูกค้า";
        GridHelper.WireFocusHighlight(_cmbCustomer);
        custBar.Controls.Add(_cmbCustomer);

        _btnUndo.Text = "↶ ยกเลิกโพยล่าสุด (Undo)";
        _btnUndo.Width = 180;
        _btnUndo.Height = 32;
        _btnUndo.BackColor = AppTheme.Warning;
        _btnUndo.ForeColor = Color.White;
        _btnUndo.FlatStyle = FlatStyle.Flat;
        _btnUndo.FlatAppearance.BorderSize = 0;
        _btnUndo.Margin = new Padding(20, 0, 0, 0);
        _btnUndo.Click += async (_, _) => await UndoLastAsync();
        custBar.Controls.Add(_btnUndo);

        root.Controls.Add(custBar, 0, 1);

        // 5 Entry rows matching FSELL
        var entryBox = new GroupBox
        {
            Text = "กรอกรายการ (เลือกแถวที่ต้องการ พิมพ์แล้วกด Enter)",
            Dock = DockStyle.Fill,
            Font = AppTheme.SectionFont,
            BackColor = AppTheme.CardBackground,
            Padding = new Padding(12),
            AutoSize = true
        };

        var tbl = new TableLayoutPanel { Dock = DockStyle.Fill, AutoSize = true, ColumnCount = 6, RowCount = 5 };
        tbl.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 190));
        tbl.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 120));
        tbl.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 130));
        tbl.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 130));
        tbl.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 130));
        tbl.ColumnStyles.Add(new ColumnStyle(SizeType.AutoSize));

        AddEntryRow(tbl, 0, EntryMode.TwoDirect, "1) 2 ตัว (00–99)", "เลข", "บน", "ล่าง", null);
        AddEntryRow(tbl, 1, EntryMode.ThreeDirectToad, "2) 3 ตัว บน/โต๊ด/ล่าง", "เลข", "บน", "โต๊ด", "ล่าง");
        AddEntryRow(tbl, 2, EntryMode.ThreePerm, "3) ก3 / ก6 (กลับทุกชุด)", "เลข", "บน", "ล่าง", null);
        AddEntryRow(tbl, 3, EntryMode.Run, "4) เลขวิ่ง (0–9)", "เลขวิ่ง", "วิ่ง 2 ตัว", "วิ่ง 3 ตัว", null);
        AddEntryRow(tbl, 4, EntryMode.Door19, "5) 19 ประตู (0–9)", "เลขรูด", "บน", "ล่าง", null);

        entryBox.Controls.Add(tbl);
        root.Controls.Add(entryBox, 0, 2);

        _lblFeedback.AutoSize = true;
        _lblFeedback.Font = AppTheme.SectionFont;
        _lblFeedback.ForeColor = AppTheme.Success;
        _lblFeedback.Margin = new Padding(4, 10, 0, 6);
        _lblFeedback.Text = "พร้อมกรอกโพย — พิมพ์ชื่อลูกค้าแล้วกด Tab/Enter";
        root.Controls.Add(_lblFeedback, 0, 3);

        // Recent slips grid
        var recentGrp = new GroupBox
        {
            Text = "รายการโพยล่าสุดในงวดนี้",
            Dock = DockStyle.Fill,
            Font = AppTheme.SectionFont,
            BackColor = AppTheme.CardBackground,
            Padding = new Padding(8)
        };
        GridHelper.ConfigureStandardGrid(_gridRecent);
        GridHelper.AddTextColumn(_gridRecent, "Id", "ID", 70, DataGridViewContentAlignment.MiddleRight);
        GridHelper.AddTextColumn(_gridRecent, "CustomerName", "ลูกค้า", 160);
        GridHelper.AddTextColumn(_gridRecent, "EntryModeLabel", "ประเภทการกรอก", 170);
        GridHelper.AddTextColumn(_gridRecent, "RawInput", "ข้อมูลดิบ (เลข|ยอด1|ยอด2|ยอด3)", 240);
        GridHelper.AddTextColumn(_gridRecent, "CreatedAt", "เวลา", 160);
        _gridRecent.Dock = DockStyle.Fill;
        recentGrp.Controls.Add(_gridRecent);
        root.Controls.Add(recentGrp, 0, 4);

        Controls.Add(root);
    }

    private void AddEntryRow(
        TableLayoutPanel tbl,
        int rowIndex,
        EntryMode mode,
        string rowLabel,
        string numPlaceholder,
        string amt1Label,
        string amt2Label,
        string? amt3Label)
    {
        tbl.Controls.Add(new Label
        {
            Text = rowLabel,
            AutoSize = true,
            Font = AppTheme.BoldFont,
            ForeColor = AppTheme.NavBackground,
            Anchor = AnchorStyles.Left,
            Margin = new Padding(0, 8, 8, 6)
        }, 0, rowIndex);

        int maxDigits = mode switch
        {
            EntryMode.TwoDirect => 2,
            EntryMode.ThreeDirectToad or EntryMode.ThreePerm => 3,
            _ => 1
        };

        var txtNum = CreateInputBox(numPlaceholder, maxDigits, 95);
        var txtAmt1 = CreateInputBox(amt1Label, 12, 110);
        var txtAmt2 = CreateInputBox(amt2Label, 12, 110);
        TextBox? txtAmt3 = amt3Label is not null ? CreateInputBox(amt3Label, 12, 110) : null;

        var btnSave = new Button
        {
            Text = "บันทึก ↵",
            Width = 96,
            Height = 30,
            BackColor = AppTheme.Primary,
            ForeColor = Color.White,
            FlatStyle = FlatStyle.Flat,
            Font = AppTheme.BoldFont,
            Margin = new Padding(4, 3, 0, 3)
        };
        btnSave.FlatAppearance.BorderSize = 0;

        async Task SubmitAsync()
        {
            if (_busy) return;
            _busy = true;
            btnSave.Enabled = false;
            try
            {
                _errorProvider.Clear();
                var req = new FastEntryRowRequest(
                    _periodId,
                    _cmbCustomer.Text,
                    mode,
                    txtNum.Text,
                    txtAmt1.Text,
                    txtAmt2.Text,
                    txtAmt3?.Text ?? string.Empty);

                var res = await _betEntryService.SubmitFastEntryAsync(req);
                if (!res.Success)
                {
                    _lblFeedback.ForeColor = AppTheme.Danger;
                    _lblFeedback.Text = "⚠ " + res.Message;
                    _errorProvider.SetError(string.IsNullOrWhiteSpace(_cmbCustomer.Text) ? _cmbCustomer : txtNum, res.Message);
                    return;
                }

                _lblFeedback.ForeColor = AppTheme.Success;
                _lblFeedback.Text = "✓ " + res.Message;
                txtNum.Clear();
                txtAmt1.Clear();
                txtAmt2.Clear();
                txtAmt3?.Clear();
                txtNum.Focus();

                await ReloadRecentAsync();
                BetsChanged?.Invoke(this, EventArgs.Empty);
            }
            catch (Exception ex)
            {
                _lblFeedback.ForeColor = AppTheme.Danger;
                _lblFeedback.Text = $"เกิดข้อผิดพลาด: {ex.Message}";
            }
            finally
            {
                btnSave.Enabled = true;
                _busy = false;
            }
        }

        void WireEnter(TextBox box, Control? next)
        {
            box.KeyDown += async (_, e) =>
            {
                if (e.KeyCode != Keys.Enter) return;
                e.SuppressKeyPress = true;
                if (next is not null)
                    next.Focus();
                else
                    await SubmitAsync();
            };
        }

        WireEnter(txtNum, txtAmt1);
        WireEnter(txtAmt1, txtAmt2);
        WireEnter(txtAmt2, txtAmt3);
        if (txtAmt3 is not null)
            WireEnter(txtAmt3, null);

        btnSave.Click += async (_, _) => await SubmitAsync();

        tbl.Controls.Add(txtNum, 1, rowIndex);
        tbl.Controls.Add(txtAmt1, 2, rowIndex);
        tbl.Controls.Add(txtAmt2, 3, rowIndex);
        tbl.Controls.Add(txtAmt3 is not null ? txtAmt3 : new Label { Text = "" }, 4, rowIndex);
        tbl.Controls.Add(btnSave, 5, rowIndex);
    }

    private static TextBox CreateInputBox(string placeholder, int maxLength, int width)
    {
        var tb = new TextBox
        {
            PlaceholderText = placeholder,
            MaxLength = maxLength,
            Width = width,
            Font = new Font("Segoe UI", 10.5f),
            TextAlign = HorizontalAlignment.Right,
            AccessibleName = placeholder,
            Margin = new Padding(4, 4, 8, 4)
        };
        GridHelper.WireFocusHighlight(tb);
        return tb;
    }

    public async Task LoadPeriodAsync(long periodId)
    {
        _periodId = periodId;
        await ReloadRecentAsync();
    }

    private async Task ReloadRecentAsync()
    {
        var customers = await _repo.GetCustomersAsync();
        var currentText = _cmbCustomer.Text;
        _cmbCustomer.Items.Clear();
        foreach (var c in customers)
            _cmbCustomer.Items.Add(c.Name);
        _cmbCustomer.Text = currentText;

        var slips = await _repo.GetRecentSlipsAsync(_periodId, 50);
        var rows = slips.Select(static s => new SlipRow(
            s.Id,
            s.CustomerName,
            s.EntryMode.ToString(),
            s.RawInput,
            DateTime.TryParse(s.CreatedAt, out var dt) ? dt.ToLocalTime().ToString("dd/MM HH:mm:ss") : s.CreatedAt)).ToList();

        _gridRecent.DataSource = new BindingSource { DataSource = rows };
    }

    private async Task UndoLastAsync()
    {
        try
        {
            _btnUndo.Enabled = false;
            int deleted = await _betEntryService.UndoLastSlipAsync(_periodId);
            if (deleted > 0)
            {
                _lblFeedback.ForeColor = AppTheme.Warning;
                _lblFeedback.Text = "↶ ยกเลิกโพยล่าสุดเรียบร้อยแล้ว";
                await ReloadRecentAsync();
                BetsChanged?.Invoke(this, EventArgs.Empty);
            }
            else
            {
                _lblFeedback.ForeColor = AppTheme.TextMuted;
                _lblFeedback.Text = "ไม่มีโพยให้ยกเลิก";
            }
        }
        catch (Exception ex)
        {
            _lblFeedback.ForeColor = AppTheme.Danger;
            _lblFeedback.Text = $"เกิดข้อผิดพลาด: {ex.Message}";
        }
        finally
        {
            _btnUndo.Enabled = true;
        }
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) _errorProvider.Dispose();
        base.Dispose(disposing);
    }

    private sealed record SlipRow(long Id, string CustomerName, string EntryModeLabel, string RawInput, string CreatedAt);
}
