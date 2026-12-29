using System.Drawing;
using System.Windows.Forms;
using Lotto.Application.Interfaces;
using Lotto.Application.Services;
using Lotto.Domain.Entities;
using Lotto.Domain.Enums;
using Lotto.WinForms.Dialogs;
using Lotto.WinForms.Theme;
using Lotto.WinForms.Views;

namespace Lotto.WinForms.Shell;

public sealed class MainForm : Form
{
    private readonly PeriodService _periodService;
    private readonly BetEntryService _betEntryService;
    private readonly ILegacyXlsmImporter _importer;

    private readonly RateLimitView _rateLimitView;
    private readonly FastEntryView _fastEntryView;
    private readonly BetListView _betListView;
    private readonly SalesSummaryView _salesSummaryView;
    private readonly RiskCutView _riskCutView;
    private readonly PrizeSummaryView _prizeSummaryView;
    private readonly CustomerLedgerView _customerLedgerView;

    private readonly ComboBox _cmbPeriod = new();
    private readonly Panel _contentHost = new();
    private readonly ToolStripStatusLabel _lblDb = new();
    private readonly ToolStripStatusLabel _lblTotals = new();
    private readonly ToolStripStatusLabel _lblBackup = new();
    private readonly List<Button> _navButtons = [];

    private long _currentPeriodId;
    private string _activeMenuKey = "fast_entry";
    private bool _loadingPeriods;

    public MainForm(
        PeriodService periodService,
        BetEntryService betEntryService,
        ILegacyXlsmImporter importer,
        RateLimitView rateLimitView,
        FastEntryView fastEntryView,
        BetListView betListView,
        SalesSummaryView salesSummaryView,
        RiskCutView riskCutView,
        PrizeSummaryView prizeSummaryView,
        CustomerLedgerView customerLedgerView)
    {
        _periodService = periodService;
        _betEntryService = betEntryService;
        _importer = importer;
        _rateLimitView = rateLimitView;
        _fastEntryView = fastEntryView;
        _betListView = betListView;
        _salesSummaryView = salesSummaryView;
        _riskCutView = riskCutView;
        _prizeSummaryView = prizeSummaryView;
        _customerLedgerView = customerLedgerView;

        _fastEntryView.BetsChanged += async (_, _) => await RefreshStatusBarAsync();
        _betListView.BetsChanged += async (_, _) => await RefreshStatusBarAsync();

        Text = "Lotto Manager — Native WinForms (.NET 8 LTS)";
        AutoScaleMode = AutoScaleMode.Dpi;
        MinimumSize = new Size(1180, 720);
        Size = new Size(1360, 820);
        StartPosition = FormStartPosition.CenterScreen;
        Font = AppTheme.BodyFont;

        BuildShell();
        Shown += async (_, _) => await InitializeAsync();
    }

    private void BuildShell()
    {
        // Top header bar
        var header = new Panel
        {
            Dock = DockStyle.Top,
            Height = 58,
            BackColor = AppTheme.HeaderBackground,
            Padding = new Padding(14, 8, 14, 8)
        };
        header.Paint += (_, e) =>
        {
            using var pen = new Pen(AppTheme.BorderSubtle);
            e.Graphics.DrawLine(pen, 0, header.Height - 1, header.Width, header.Height - 1);
        };

        var headerFlow = new FlowLayoutPanel { Dock = DockStyle.Fill, AutoSize = true, WrapContents = false };
        headerFlow.Controls.Add(new Label
        {
            Text = "LOTTO MANAGER",
            Font = new Font("Segoe UI", 12.5f, FontStyle.Bold),
            ForeColor = AppTheme.NavBackground,
            AutoSize = true,
            Margin = new Padding(0, 6, 24, 0)
        });

        headerFlow.Controls.Add(new Label { Text = "งวด:", Font = AppTheme.BoldFont, AutoSize = true, Margin = new Padding(0, 7, 6, 0) });
        _cmbPeriod.DropDownStyle = ComboBoxStyle.DropDownList;
        _cmbPeriod.Width = 220;
        _cmbPeriod.Margin = new Padding(0, 4, 8, 0);
        _cmbPeriod.SelectedIndexChanged += async (_, _) =>
        {
            if (_loadingPeriods || _cmbPeriod.SelectedItem is not PeriodItem item) return;
            _currentPeriodId = item.Period.Id;
            await ShowMenuAsync(_activeMenuKey);
            await RefreshStatusBarAsync();
        };
        headerFlow.Controls.Add(_cmbPeriod);

        var btnNewPeriod = MakeHeaderButton("+ งวดใหม่", AppTheme.Primary);
        btnNewPeriod.Click += async (_, _) => await CreateNewPeriodAsync();
        var btnImport = MakeHeaderButton("นำเข้า .xlsm", AppTheme.Success);
        btnImport.Click += async (_, _) => await ImportXlsmAsync();
        var btnBackup = MakeHeaderButton("สำรองข้อมูล", AppTheme.NavBackground);
        btnBackup.Click += async (_, _) => await BackupAsync();
        var btnRestore = MakeHeaderButton("กู้คืนข้อมูล", AppTheme.Warning);
        btnRestore.Click += async (_, _) => await RestoreAsync();

        headerFlow.Controls.AddRange([btnNewPeriod, btnImport, btnBackup, btnRestore]);
        header.Controls.Add(headerFlow);

        // Left navigation rail (13 legacy MENU items)
        var navPanel = new Panel
        {
            Dock = DockStyle.Left,
            Width = 262,
            BackColor = AppTheme.NavBackground,
            AutoScroll = true,
            Padding = new Padding(0, 8, 0, 8)
        };

        (string Key, string Label)[] menuItems =
        [
            ("rates", "1. อัตราจ่าย / เลขอั้น"),
            ("fast_entry", "2.1 กรอกโพย"),
            ("bet_list", "2.2 ดูโพย"),
            ("sales_summary", "3. สรุปยอดขาย"),
            ("cut_2up", "4. ตัดส่ง 2 ตัวบน"),
            ("cut_2dn", "5. ตัดส่ง 2 ตัวล่าง"),
            ("cut_3up", "6. ตัดส่ง 3 ตัวบน"),
            ("cut_3dn", "7. ตัดส่ง 3 ตัวล่าง"),
            ("cut_r2", "8. ตัดส่ง วิ่ง 2 ตัว"),
            ("cut_r3", "9. ตัดส่ง วิ่ง 3 ตัว"),
            ("prize", "10. สรุปรางวัล / กำไร"),
            ("ledger", "11. สรุปยอดหนี้ลูกค้า"),
            ("exit", "0. ออก")
        ];

        int y = 8;
        foreach (var (key, label) in menuItems)
        {
            var btn = new Button
            {
                Text = "  " + label,
                Tag = key,
                TextAlign = ContentAlignment.MiddleLeft,
                Location = new Point(6, y),
                Size = new Size(248, 44),
                FlatStyle = FlatStyle.Flat,
                ForeColor = AppTheme.NavText,
                BackColor = AppTheme.NavBackground,
                Font = AppTheme.BodyFont,
                Cursor = Cursors.Hand
            };
            btn.FlatAppearance.BorderSize = 0;
            btn.FlatAppearance.MouseOverBackColor = AppTheme.NavHover;
            btn.Click += async (_, _) =>
            {
                if (key == "exit")
                {
                    Close();
                    return;
                }
                await ShowMenuAsync(key);
            };
            _navButtons.Add(btn);
            navPanel.Controls.Add(btn);
            y += 48;
        }

        // Content host
        _contentHost.Dock = DockStyle.Fill;
        _contentHost.BackColor = AppTheme.ContentBackground;

        // Status strip
        var status = new StatusStrip { BackColor = Color.White };
        _lblDb.Spring = false;
        _lblTotals.Spring = true;
        _lblTotals.TextAlign = ContentAlignment.MiddleCenter;
        _lblBackup.Spring = false;
        status.Items.AddRange([_lblDb, _lblTotals, _lblBackup]);

        Controls.Add(_contentHost);
        Controls.Add(navPanel);
        Controls.Add(header);
        Controls.Add(status);
    }

    private static Button MakeHeaderButton(string text, Color bg)
    {
        var btn = new Button
        {
            Text = text,
            AutoSize = true,
            MinimumSize = new Size(96, 30),
            BackColor = bg,
            ForeColor = Color.White,
            FlatStyle = FlatStyle.Flat,
            Font = AppTheme.BoldFont,
            Margin = new Padding(4, 2, 4, 2)
        };
        btn.FlatAppearance.BorderSize = 0;
        return btn;
    }

    private async Task InitializeAsync()
    {
        try
        {
            Cursor = Cursors.WaitCursor;
            var periods = await _periodService.EnsureInitializedAsync();
            BindPeriods(periods, periods[0].Id);
            await ShowMenuAsync("fast_entry");
            await RefreshStatusBarAsync();
        }
        catch (Exception ex)
        {
            MessageBox.Show($"ไม่สามารถเปิดฐานข้อมูลได้:\n{ex.Message}", "ข้อผิดพลาด", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
        finally
        {
            Cursor = Cursors.Default;
        }
    }

    private void BindPeriods(IReadOnlyList<DrawPeriod> periods, long selectId)
    {
        _loadingPeriods = true;
        try
        {
            _cmbPeriod.Items.Clear();
            int selectIdx = 0;
            for (int i = 0; i < periods.Count; i++)
            {
                _cmbPeriod.Items.Add(new PeriodItem(periods[i]));
                if (periods[i].Id == selectId) selectIdx = i;
            }
            if (_cmbPeriod.Items.Count > 0)
            {
                _cmbPeriod.SelectedIndex = selectIdx;
                _currentPeriodId = periods[selectIdx].Id;
            }
        }
        finally
        {
            _loadingPeriods = false;
        }
    }

    private async Task ShowMenuAsync(string key)
    {
        if (_currentPeriodId == 0) return;
        _activeMenuKey = key;

        foreach (var btn in _navButtons)
            btn.BackColor = Equals(btn.Tag, key) ? AppTheme.NavActive : AppTheme.NavBackground;

        _contentHost.SuspendLayout();
        try
        {
            _contentHost.Controls.Clear();
            Control nextView;

            switch (key)
            {
                case "rates":
                    await _rateLimitView.LoadPeriodAsync(_currentPeriodId);
                    nextView = _rateLimitView;
                    break;
                case "fast_entry":
                    await _fastEntryView.LoadPeriodAsync(_currentPeriodId);
                    nextView = _fastEntryView;
                    break;
                case "bet_list":
                    await _betListView.LoadPeriodAsync(_currentPeriodId);
                    nextView = _betListView;
                    break;
                case "sales_summary":
                    await _salesSummaryView.LoadPeriodAsync(_currentPeriodId);
                    nextView = _salesSummaryView;
                    break;
                case "cut_2up":
                    await _riskCutView.LoadAsync(_currentPeriodId, BetType.TwoUp);
                    nextView = _riskCutView;
                    break;
                case "cut_2dn":
                    await _riskCutView.LoadAsync(_currentPeriodId, BetType.TwoDown);
                    nextView = _riskCutView;
                    break;
                case "cut_3up":
                    await _riskCutView.LoadAsync(_currentPeriodId, BetType.ThreeUp);
                    nextView = _riskCutView;
                    break;
                case "cut_3dn":
                    await _riskCutView.LoadAsync(_currentPeriodId, BetType.ThreeDown);
                    nextView = _riskCutView;
                    break;
                case "cut_r2":
                    await _riskCutView.LoadAsync(_currentPeriodId, BetType.RunTwo);
                    nextView = _riskCutView;
                    break;
                case "cut_r3":
                    await _riskCutView.LoadAsync(_currentPeriodId, BetType.RunThree);
                    nextView = _riskCutView;
                    break;
                case "prize":
                    await _prizeSummaryView.LoadPeriodAsync(_currentPeriodId);
                    nextView = _prizeSummaryView;
                    break;
                case "ledger":
                    await _customerLedgerView.LoadPeriodAsync(_currentPeriodId);
                    nextView = _customerLedgerView;
                    break;
                default:
                    await _fastEntryView.LoadPeriodAsync(_currentPeriodId);
                    nextView = _fastEntryView;
                    break;
            }

            nextView.Dock = DockStyle.Fill;
            _contentHost.Controls.Add(nextView);
        }
        catch (Exception ex)
        {
            MessageBox.Show($"เกิดข้อผิดพลาดในการโหลดหน้าจอ:\n{ex.Message}", "ข้อผิดพลาด", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
        finally
        {
            _contentHost.ResumeLayout();
        }
    }

    private async Task RefreshStatusBarAsync()
    {
        _lblDb.Text = $"DB: {Path.GetFileName(_periodService.DatabasePath)} (WAL)";
        if (_currentPeriodId > 0)
        {
            var (count, total) = await _betEntryService.GetBetTotalsAsync(_currentPeriodId);
            _lblTotals.Text = $"รายการในงวด: {count:#,##0} รายการ  |  ยอดรวมสุทธิ: {total:#,##0.00} บาท";
        }
        _lblBackup.Text = $"Backup ล่าสุด: {_periodService.GetLastBackupTimeText() ?? "ยังไม่มี"}";
    }

    private async Task CreateNewPeriodAsync()
    {
        using var dlg = new PeriodManagerDialog();
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        try
        {
            var created = await _periodService.CreatePeriodAsync(dlg.PeriodCode, dlg.PeriodTitle);
            var periods = await _periodService.GetPeriodsAsync();
            BindPeriods(periods, created.Id);
            await ShowMenuAsync(_activeMenuKey);
            await RefreshStatusBarAsync();
        }
        catch (Exception ex)
        {
            MessageBox.Show($"สร้างงวดไม่สำเร็จ: {ex.Message}", "ข้อผิดพลาด", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }

    private async Task ImportXlsmAsync()
    {
        if (_currentPeriodId == 0) return;
        using var ofd = new OpenFileDialog
        {
            Title = "เลือกไฟล์ lotto_v3.xlsm เพื่อนำเข้า (Read-Only, ไม่รัน VBA)",
            Filter = "Excel Macro-Enabled Workbook (*.xlsm;*.xlsx)|*.xlsm;*.xlsx"
        };
        if (ofd.ShowDialog(this) != DialogResult.OK) return;

        try
        {
            Cursor = Cursors.WaitCursor;
            var summary = await _importer.ImportAsync(ofd.FileName, _currentPeriodId, replaceExistingImports: true);
            await ShowMenuAsync(_activeMenuKey);
            await RefreshStatusBarAsync();

            var warnText = summary.Warnings.Count > 0
                ? "\n\nคำเตือน:\n- " + string.Join("\n- ", summary.Warnings)
                : string.Empty;

            var detailText = summary.PayoutRatesImported == 0 && summary.LimitsImported == 0
                ? $"นำเข้าสำเร็จ: โพย {summary.BetLinesImported:#,##0} รายการ (ใช้อัตราจ่ายและเลขอั้นเดิม)"
                : $"นำเข้าข้อมูลสำเร็จ (ไม่รัน Macro/VBA):\n" +
                  $"- อัตราจ่ายปกติ: {summary.PayoutRatesImported} รายการ\n" +
                  $"- เลขอั้น: {summary.LimitsImported} รายการ\n" +
                  $"- รายการโพย: {summary.BetLinesImported:#,##0} รายการ\n" +
                  $"- ผลรางวัล: {summary.ResultsImported} ช่อง";

            MessageBox.Show(
                detailText + warnText,
                "นำเข้าสำเร็จ",
                MessageBoxButtons.OK,
                MessageBoxIcon.Information);
        }
        catch (Exception ex)
        {
            MessageBox.Show($"นำเข้าไม่สำเร็จ:\n{ex.Message}", "ข้อผิดพลาด", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
        finally
        {
            Cursor = Cursors.Default;
        }
    }

    private async Task BackupAsync()
    {
        using var fbd = new FolderBrowserDialog
        {
            Description = "เลือกโฟลเดอร์ปลายทางสำหรับบันทึกไฟล์สำรองข้อมูล (.db)",
            UseDescriptionForTitle = true,
            InitialDirectory = _periodService.BackupDirectory,
            ShowNewFolderButton = true
        };
        if (fbd.ShowDialog(this) != DialogResult.OK || string.IsNullOrWhiteSpace(fbd.SelectedPath))
            return;

        try
        {
            Cursor = Cursors.WaitCursor;
            string path = await _periodService.BackupNowAsync("manual", fbd.SelectedPath);
            await RefreshStatusBarAsync();
            MessageBox.Show($"สำรองฐานข้อมูลเรียบร้อย (VACUUM INTO):\n{path}", "สำรองข้อมูลสำเร็จ", MessageBoxButtons.OK, MessageBoxIcon.Information);
        }
        catch (Exception ex)
        {
            MessageBox.Show($"สำรองข้อมูลไม่สำเร็จ:\n{ex.Message}", "ข้อผิดพลาด", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
        finally
        {
            Cursor = Cursors.Default;
        }
    }

    private async Task RestoreAsync()
    {
        using var ofd = new OpenFileDialog
        {
            Title = "เลือกไฟล์สำรองข้อมูล (.db) เพื่อกู้คืน",
            Filter = "SQLite Backup (*.db)|*.db|All files (*.*)|*.*",
            InitialDirectory = _periodService.BackupDirectory
        };
        if (ofd.ShowDialog(this) != DialogResult.OK) return;

        var info = new FileInfo(ofd.FileName);
        var confirm = MessageBox.Show(
            this,
            $"ยืนยันกู้คืนข้อมูลจากไฟล์นี้?\n\n" +
            $"ไฟล์: {info.Name}\n" +
            $"ขนาด: {info.Length / 1024.0:#,##0.0} KB\n" +
            $"แก้ไขล่าสุด: {info.LastWriteTime:dd/MM/yyyy HH:mm:ss}\n\n" +
            $"* ระบบจะสำรองข้อมูลปัจจุบันอัตโนมัติก่อนสลับไฟล์ (pre_restore)",
            "ยืนยันการกู้คืนข้อมูล",
            MessageBoxButtons.YesNo,
            MessageBoxIcon.Warning,
            MessageBoxDefaultButton.Button2);

        if (confirm != DialogResult.Yes) return;

        try
        {
            Cursor = Cursors.WaitCursor;
            string safetyBackup = await _periodService.RestoreBackupAsync(ofd.FileName);
            await InitializeAsync();
            MessageBox.Show(
                $"กู้คืนข้อมูลเรียบร้อยแล้ว\n\n" +
                $"กู้คืนจาก:\n{ofd.FileName}\n\n" +
                $"สำรองข้อมูลเดิมอัตโนมัติไว้ที่:\n{safetyBackup}",
                "กู้คืนข้อมูลสำเร็จ",
                MessageBoxButtons.OK,
                MessageBoxIcon.Information);
        }
        catch (Exception ex)
        {
            MessageBox.Show($"กู้คืนข้อมูลไม่สำเร็จ:\n{ex.Message}", "ข้อผิดพลาด", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
        finally
        {
            Cursor = Cursors.Default;
        }
    }

    private sealed record PeriodItem(DrawPeriod Period)
    {
        public override string ToString() => $"{Period.PeriodCode} — {Period.Title}";
    }
}
