using System.Drawing;
using System.Windows.Forms;
using Lotto.WinForms.Theme;

namespace Lotto.WinForms.Dialogs;

/// <summary>
/// Destructive-action confirmation dialog requiring exact 4-digit CSPRNG code entry.
/// </summary>
public sealed class ConfirmClearDialog : Form
{
    private readonly string _expectedCode;
    private readonly TextBox _txtCode;
    private readonly ErrorProvider _errorProvider = new();

    public string EnteredCode => _txtCode.Text.Trim();

    public ConfirmClearDialog(string scopeLabel, int itemCount, decimal totalAmount, string expectedCode)
    {
        _expectedCode = expectedCode;
        Text = "ยืนยันการล้างข้อมูล";
        FormBorderStyle = FormBorderStyle.FixedDialog;
        StartPosition = FormStartPosition.CenterParent;
        MaximizeBox = false;
        MinimizeBox = false;
        AutoScaleMode = AutoScaleMode.Dpi;
        ClientSize = new Size(440, 260);
        BackColor = AppTheme.CardBackground;
        Font = AppTheme.BodyFont;

        var layout = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            Padding = new Padding(20),
            ColumnCount = 1,
            RowCount = 5
        };
        layout.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        layout.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        layout.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        layout.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        layout.RowStyles.Add(new RowStyle(SizeType.Percent, 100));

        var lblWarn = new Label
        {
            Text = $"⚠ คุณกำลังจะล้างข้อมูล: {scopeLabel}",
            Font = AppTheme.SectionFont,
            ForeColor = AppTheme.Danger,
            AutoSize = true,
            Margin = new Padding(0, 0, 0, 8)
        };

        var lblDetail = new Label
        {
            Text = $"จำนวนรายการที่จะถูกลบ: {itemCount:#,##0} รายการ (รวม {totalAmount:#,##0.##} บาท)\nระบบจะสำรองไฟล์ฐานข้อมูล (VACUUM INTO) ให้อัตโนมัติก่อนลบ",
            AutoSize = true,
            ForeColor = AppTheme.TextPrimary,
            Margin = new Padding(0, 0, 0, 12)
        };

        var lblPrompt = new Label
        {
            Text = $"กรุณาพิมพ์รหัสยืนยัน 4 หลักนี้:   {expectedCode}",
            Font = new Font("Segoe UI", 12f, FontStyle.Bold),
            ForeColor = AppTheme.NavBackground,
            AutoSize = true,
            Margin = new Padding(0, 0, 0, 8)
        };

        _txtCode = new TextBox
        {
            Width = 180,
            Font = new Font("Consolas", 14f, FontStyle.Bold),
            MaxLength = 4,
            TextAlign = HorizontalAlignment.Center,
            AccessibleName = "รหัสยืนยัน 4 หลัก"
        };

        var btnPanel = new FlowLayoutPanel
        {
            FlowDirection = FlowDirection.RightToLeft,
            Dock = DockStyle.Bottom,
            AutoSize = true,
            Padding = new Padding(0, 16, 0, 0)
        };

        var btnCancel = new Button { Text = "ยกเลิก", Width = 100, Height = 34, DialogResult = DialogResult.Cancel };
        var btnConfirm = new Button
        {
            Text = "ยืนยันลบข้อมูล",
            Width = 130,
            Height = 34,
            BackColor = AppTheme.Danger,
            ForeColor = Color.White,
            FlatStyle = FlatStyle.Flat
        };
        btnConfirm.FlatAppearance.BorderSize = 0;
        btnConfirm.Click += (_, _) =>
        {
            if (!string.Equals(EnteredCode, _expectedCode, StringComparison.Ordinal))
            {
                _errorProvider.SetError(_txtCode, "รหัสยืนยัน 4 หลักไม่ตรงกัน");
                _txtCode.Focus();
                return;
            }
            _errorProvider.SetError(_txtCode, string.Empty);
            DialogResult = DialogResult.OK;
            Close();
        };

        btnPanel.Controls.Add(btnCancel);
        btnPanel.Controls.Add(btnConfirm);

        layout.Controls.Add(lblWarn, 0, 0);
        layout.Controls.Add(lblDetail, 0, 1);
        layout.Controls.Add(lblPrompt, 0, 2);
        layout.Controls.Add(_txtCode, 0, 3);
        layout.Controls.Add(btnPanel, 0, 4);

        Controls.Add(layout);
        AcceptButton = btnConfirm;
        CancelButton = btnCancel;
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) _errorProvider.Dispose();
        base.Dispose(disposing);
    }
}
