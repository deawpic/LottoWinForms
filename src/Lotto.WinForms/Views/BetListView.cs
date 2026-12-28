using System.Drawing;
using System.Windows.Forms;
using Lotto.Application.Interfaces;
using Lotto.Application.Services;
using Lotto.Domain.Enums;
using Lotto.WinForms.Dialogs;
using Lotto.WinForms.Helpers;
using Lotto.WinForms.Theme;

namespace Lotto.WinForms.Views;

public sealed class BetListView : UserControl
{
    private readonly ILottoRepository _repo;
    private readonly BetEntryService _betEntryService;
    private readonly ConfirmationTokenService _tokenService;
    private readonly ComboBox _cmbType = new();
    private readonly TextBox _txtCustomer = new();
    private readonly TextBox _txtNumber = new();
    private readonly DataGridView _grid = new();
    private readonly Label _lblSummary = new();
    private readonly Label _lblEmpty = new();
    private readonly Button _btnResetFilter = new();
    private readonly Button _btnDeleteSelected = new();
    private long _periodId;

    public event EventHandler? BetsChanged;

    public BetListView(ILottoRepository repo, BetEntryService betEntryService, ConfirmationTokenService tokenService)
    {
        _repo = repo;
        _betEntryService = betEntryService;
        _tokenService = tokenService;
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
            Text = "2.2 ดูรายการโพยทั้งหมด / ค้นหา / ล้างข้อมูลอย่างปลอดภัย",
            Font = AppTheme.TitleFont,
            ForeColor = AppTheme.NavBackground,
            AutoSize = true,
            Margin = new Padding(0, 0, 0, 10)
        }, 0, 0);

        // Filter bar
        var bar = new FlowLayoutPanel
        {
            Dock = DockStyle.Fill,
            AutoSize = true,
            BackColor = AppTheme.CardBackground,
            Padding = new Padding(10),
            Margin = new Padding(0, 0, 0, 8)
        };

        _cmbType.DropDownStyle = ComboBoxStyle.DropDownList;
        _cmbType.Width = 150;
        _cmbType.Items.Add(new TypeOption(null, "ทุกประเภท"));
        foreach (var bt in BetTypeExtensions.CutEligibleTypes)
            _cmbType.Items.Add(new TypeOption(bt, bt.ToThaiLabel()));
        _cmbType.Items.Add(new TypeOption(BetType.ThreeToadAdj, BetType.ThreeToadAdj.ToThaiLabel()));
        _cmbType.SelectedIndex = 0;

        _txtCustomer.PlaceholderText = "ค้นหาชื่อลูกค้า";
        _txtCustomer.Width = 150;
        _txtNumber.PlaceholderText = "ค้นหาเลข";
        _txtNumber.Width = 90;

        var btnSearch = new Button { Text = "กรอง", Width = 78, Height = 36, BackColor = AppTheme.Primary, ForeColor = Color.White, FlatStyle = FlatStyle.Flat };
        btnSearch.FlatAppearance.BorderSize = 0;
        btnSearch.Click += async (_, _) => await ReloadAsync();

        _btnResetFilter.Text = "ล้างตัวกรอง";
        _btnResetFilter.Width = 108;
        _btnResetFilter.Height = 36;
        _btnResetFilter.Click += async (_, _) =>
        {
            _cmbType.SelectedIndex = 0;
            _txtCustomer.Clear();
            _txtNumber.Clear();
            await ReloadAsync();
        };

        _btnDeleteSelected.Text = "ลบที่เลือก (0)";
        _btnDeleteSelected.Width = 138;
        _btnDeleteSelected.Height = 36;
        _btnDeleteSelected.BackColor = AppTheme.Danger;
        _btnDeleteSelected.ForeColor = Color.White;
        _btnDeleteSelected.FlatStyle = FlatStyle.Flat;
        _btnDeleteSelected.FlatAppearance.BorderSize = 0;
        _btnDeleteSelected.Enabled = false;
        _btnDeleteSelected.Margin = new Padding(16, 0, 4, 0);
        _btnDeleteSelected.Click += async (_, _) => await DeleteSelectedRowsAsync();

        var btnClearType = new Button { Text = "ล้างเฉพาะประเภทนี้", Width = 158, Height = 36, BackColor = AppTheme.Warning, ForeColor = Color.White, FlatStyle = FlatStyle.Flat, Margin = new Padding(8, 0, 4, 0) };
        btnClearType.FlatAppearance.BorderSize = 0;
        btnClearType.Click += async (_, _) => await ClearWithConfirmAsync((_cmbType.SelectedItem as TypeOption)?.Type);

        var btnClearAll = new Button { Text = "ล้างทั้งหมด", Width = 112, Height = 36, BackColor = AppTheme.Danger, ForeColor = Color.White, FlatStyle = FlatStyle.Flat };
        btnClearAll.FlatAppearance.BorderSize = 0;
        btnClearAll.Click += async (_, _) => await ClearWithConfirmAsync(null);

        bar.Controls.Add(new Label { Text = "ประเภท:", AutoSize = true, Margin = new Padding(0, 8, 2, 0) });
        bar.Controls.Add(_cmbType);
        bar.Controls.Add(_txtCustomer);
        bar.Controls.Add(_txtNumber);
        bar.Controls.Add(btnSearch);
        bar.Controls.Add(_btnResetFilter);
        bar.Controls.Add(_btnDeleteSelected);
        bar.Controls.Add(btnClearType);
        bar.Controls.Add(btnClearAll);
        root.Controls.Add(bar, 0, 1);

        _lblSummary.AutoSize = true;
        _lblSummary.Font = AppTheme.SectionFont;
        _lblSummary.ForeColor = AppTheme.TextPrimary;
        _lblSummary.Margin = new Padding(4, 2, 0, 6);
        root.Controls.Add(_lblSummary, 0, 2);

        var host = new Panel { Dock = DockStyle.Fill };
        GridHelper.ConfigureStandardGrid(_grid);
        GridHelper.AddTextColumn(_grid, "Id", "ID", 70, DataGridViewContentAlignment.MiddleRight);
        GridHelper.AddTextColumn(_grid, "BetTypeLabel", "ประเภท", 140);
        GridHelper.AddTextColumn(_grid, "NumberText", "เลข", 80, DataGridViewContentAlignment.MiddleCenter);
        GridHelper.AddTextColumn(_grid, "Amount", "ยอดเงิน (บาท)", 130, DataGridViewContentAlignment.MiddleRight, "#,##0.00");
        GridHelper.AddTextColumn(_grid, "CustomerName", "ชื่อลูกค้า", 180);
        GridHelper.AddTextColumn(_grid, "SlipId", "โพย #", 80, DataGridViewContentAlignment.MiddleRight);
        GridHelper.AddTextColumn(_grid, "CreatedAt", "เวลา", 150);
        _grid.Columns.Add(new DataGridViewButtonColumn
        {
            Name = "col_Delete",
            HeaderText = "จัดการ",
            Text = "ลบ",
            UseColumnTextForButtonValue = true,
            Width = 72
        });
        _grid.MultiSelect = true;
        _grid.Dock = DockStyle.Fill;
        _grid.SelectionChanged += (_, _) => UpdateDeleteSelectedButton();
        _grid.CellContentClick += async (_, e) =>
        {
            if (e.RowIndex < 0 || _grid.Columns[e.ColumnIndex].Name != "col_Delete") return;
            if (_grid.Rows[e.RowIndex].DataBoundItem is BetLineDisplay row)
                await DeleteRowsWithConfirmAsync([row]);
        };
        _grid.KeyDown += async (_, e) =>
        {
            if (e.KeyCode == Keys.Delete && _grid.SelectedRows.Count > 0)
            {
                e.Handled = true;
                await DeleteSelectedRowsAsync();
            }
        };

        var ctxMenu = new ContextMenuStrip { Font = AppTheme.BodyFont };
        var mnuDeleteSelected = new ToolStripMenuItem("ลบรายการที่เลือก");
        mnuDeleteSelected.Click += async (_, _) => await DeleteSelectedRowsAsync();
        var mnuDeleteSlip = new ToolStripMenuItem("ลบทั้งโพย");
        mnuDeleteSlip.Click += async (_, _) => await DeleteActiveSlipAsync();
        ctxMenu.Items.Add(mnuDeleteSelected);
        ctxMenu.Items.Add(mnuDeleteSlip);
        ctxMenu.Opening += (_, e) =>
        {
            var rows = GetSelectedDisplayRows();
            if (rows.Count == 0)
            {
                e.Cancel = true;
                return;
            }
            mnuDeleteSelected.Text = $"ลบรายการที่เลือก ({rows.Count:#,##0} แถว)";
            var active = _grid.CurrentRow?.DataBoundItem as BetLineDisplay ?? rows[0];
            mnuDeleteSlip.Text = $"ลบทั้งโพย #{active.SlipId} ({active.CustomerName})";
        };
        _grid.ContextMenuStrip = ctxMenu;
        _grid.CellMouseDown += (_, e) =>
        {
            if (e.Button != MouseButtons.Right || e.RowIndex < 0) return;
            if (!_grid.Rows[e.RowIndex].Selected)
            {
                _grid.ClearSelection();
                _grid.Rows[e.RowIndex].Selected = true;
            }
            _grid.CurrentCell = _grid.Rows[e.RowIndex].Cells[0];
        };

        _lblEmpty.Text = "ยังไม่มีรายการโพยในงวดนี้ (หรือไม่มีรายการตามตัวกรอง)";
        _lblEmpty.Dock = DockStyle.Top;
        _lblEmpty.AutoSize = false;
        _lblEmpty.Height = 40;
        _lblEmpty.TextAlign = ContentAlignment.MiddleCenter;
        _lblEmpty.ForeColor = AppTheme.TextMuted;
        _lblEmpty.Visible = false;

        host.Controls.Add(_grid);
        host.Controls.Add(_lblEmpty);
        root.Controls.Add(host, 0, 3);
        Controls.Add(root);
    }

    public async Task LoadPeriodAsync(long periodId)
    {
        _periodId = periodId;
        await ReloadAsync();
    }

    private async Task ReloadAsync()
    {
        var selectedType = (_cmbType.SelectedItem as TypeOption)?.Type;
        var lines = await _repo.GetBetLinesAsync(_periodId, selectedType, _txtCustomer.Text, _txtNumber.Text);
        var rows = lines.Select(static l => new BetLineDisplay(
            l.Id, l.SlipId, l.BetType.ToThaiLabel(), l.NumberText, l.Amount, l.CustomerName,
            DateTime.TryParse(l.CreatedAt, out var dt) ? dt.ToLocalTime().ToString("dd/MM HH:mm:ss") : l.CreatedAt)).ToList();

        _grid.DataSource = new BindingSource { DataSource = rows };
        decimal sum = rows.Sum(static r => r.Amount);
        _lblSummary.Text = $"แสดง {rows.Count:#,##0} รายการ | ยอดรวม {sum:#,##0.00} บาท (เลือกได้หลายแถวแล้วกด Delete หรือคลิกขวา)";
        _lblEmpty.Visible = rows.Count == 0;
        UpdateDeleteSelectedButton();
    }

    private List<BetLineDisplay> GetSelectedDisplayRows() =>
        _grid.SelectedRows
            .Cast<DataGridViewRow>()
            .Select(static r => r.DataBoundItem as BetLineDisplay)
            .Where(static r => r is not null)
            .Cast<BetLineDisplay>()
            .ToList();

    private void UpdateDeleteSelectedButton()
    {
        int count = _grid.SelectedRows.Count;
        _btnDeleteSelected.Text = $"ลบที่เลือก ({count:#,##0})";
        _btnDeleteSelected.Enabled = count > 0;
    }

    private Task DeleteSelectedRowsAsync()
    {
        var rows = GetSelectedDisplayRows();
        return rows.Count == 0 ? Task.CompletedTask : DeleteRowsWithConfirmAsync(rows);
    }

    private async Task DeleteRowsWithConfirmAsync(IReadOnlyList<BetLineDisplay> rows)
    {
        decimal total = rows.Sum(static r => r.Amount);
        string msg = rows.Count == 1
            ? $"ยืนยันลบรายการนี้?\n\nID #{rows[0].Id} | {rows[0].BetTypeLabel} เลข {rows[0].NumberText}\nยอดเงิน {rows[0].Amount:#,##0.00} บาท ({rows[0].CustomerName})"
            : $"ยืนยันลบรายการที่เลือกจำนวน {rows.Count:#,##0} แถว?\n\nยอดรวม {total:#,##0.00} บาท";

        var confirm = MessageBox.Show(this, msg, "ยืนยันการลบรายการ",
            MessageBoxButtons.YesNo, MessageBoxIcon.Warning, MessageBoxDefaultButton.Button2);
        if (confirm != DialogResult.Yes) return;

        var ids = rows.Select(static r => r.Id).ToArray();
        var (deletedRows, deletedAmount) = await _betEntryService.DeleteSelectedLinesAsync(_periodId, ids);
        await ReloadAsync();
        BetsChanged?.Invoke(this, EventArgs.Empty);

        MessageBox.Show(this, $"ลบสำเร็จ {deletedRows:#,##0} รายการ ({deletedAmount:#,##0.00} บาท)",
            "สำเร็จ", MessageBoxButtons.OK, MessageBoxIcon.Information);
    }

    private async Task DeleteActiveSlipAsync()
    {
        var active = _grid.CurrentRow?.DataBoundItem as BetLineDisplay ?? GetSelectedDisplayRows().FirstOrDefault();
        if (active is null) return;

        var confirm = MessageBox.Show(this,
            $"ยืนยันลบทั้งโพย #{active.SlipId} ของลูกค้า \"{active.CustomerName}\"?\n(รายการทั้งหมดที่อยู่ในโพยนี้จะถูกลบ)",
            "ยืนยันลบทั้งโพย",
            MessageBoxButtons.YesNo, MessageBoxIcon.Warning, MessageBoxDefaultButton.Button2);
        if (confirm != DialogResult.Yes) return;

        int deleted = await _betEntryService.DeleteSlipAsync(_periodId, active.SlipId);
        await ReloadAsync();
        BetsChanged?.Invoke(this, EventArgs.Empty);

        MessageBox.Show(this, deleted > 0 ? $"ลบโพย #{active.SlipId} สำเร็จ" : "ไม่พบโพยที่ต้องการลบ",
            deleted > 0 ? "สำเร็จ" : "แจ้งเตือน", MessageBoxButtons.OK,
            deleted > 0 ? MessageBoxIcon.Information : MessageBoxIcon.Warning);
    }

    private async Task ClearWithConfirmAsync(BetType? betType)
    {
        var (count, total) = await _betEntryService.GetBetTotalsAsync(_periodId, betType);
        if (count == 0)
        {
            MessageBox.Show("ไม่มีรายการให้ลบ", "แจ้งเตือน", MessageBoxButtons.OK, MessageBoxIcon.Information);
            return;
        }

        string code = _tokenService.GenerateFourDigitCode();
        string scope = betType.HasValue ? betType.Value.ToThaiLabel() : "ทั้งหมดในงวดนี้";
        using var dlg = new ConfirmClearDialog(scope, count, total, code);
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        var res = await _betEntryService.ClearBetsAsync(_periodId, betType, code, dlg.EnteredCode);
        MessageBox.Show(res.Message, res.Success ? "สำเร็จ" : "ยกเลิก", MessageBoxButtons.OK,
            res.Success ? MessageBoxIcon.Information : MessageBoxIcon.Warning);

        if (res.Success)
        {
            await ReloadAsync();
            BetsChanged?.Invoke(this, EventArgs.Empty);
        }
    }

    private sealed record TypeOption(BetType? Type, string Label)
    {
        public override string ToString() => Label;
    }

    private sealed record BetLineDisplay(long Id, long SlipId, string BetTypeLabel, string NumberText, decimal Amount, string CustomerName, string CreatedAt);
}
