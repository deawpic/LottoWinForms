using System.Drawing;
using System.Windows.Forms;
using Lotto.WinForms.Theme;

namespace Lotto.WinForms.Dialogs;

public sealed class PeriodManagerDialog : Form
{
    private readonly TextBox _txtCode;
    private readonly TextBox _txtTitle;
    private readonly ErrorProvider _errorProvider = new();

    public string PeriodCode => _txtCode.Text.Trim();
    public string PeriodTitle => _txtTitle.Text.Trim();

    public PeriodManagerDialog()
    {
        Text = "สร้างงวดหวยใหม่";
        FormBorderStyle = FormBorderStyle.FixedDialog;
        StartPosition = FormStartPosition.CenterParent;
        MaximizeBox = false;
        MinimizeBox = false;
        AutoScaleMode = AutoScaleMode.Dpi;
        ClientSize = new Size(400, 200);
        BackColor = AppTheme.CardBackground;
        Font = AppTheme.BodyFont;

        var defaultDate = DateTime.Now.ToString("yyyy-MM-dd");
        var layout = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            Padding = new Padding(20),
            ColumnCount = 2,
            RowCount = 3
        };
        layout.ColumnStyles.Add(new ColumnStyle(SizeType.AutoSize));
        layout.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));

        _txtCode = new TextBox { Dock = DockStyle.Fill, Text = defaultDate, AccessibleName = "รหัสงวด" };
        _txtTitle = new TextBox { Dock = DockStyle.Fill, Text = $"งวดวันที่ {defaultDate}", AccessibleName = "ชื่องวด" };

        layout.Controls.Add(new Label { Text = "รหัสงวด:", AutoSize = true, Anchor = AnchorStyles.Left, Margin = new Padding(0, 6, 10, 6) }, 0, 0);
        layout.Controls.Add(_txtCode, 1, 0);
        layout.Controls.Add(new Label { Text = "ชื่องวด:", AutoSize = true, Anchor = AnchorStyles.Left, Margin = new Padding(0, 6, 10, 6) }, 0, 1);
        layout.Controls.Add(_txtTitle, 1, 1);

        var btns = new FlowLayoutPanel { FlowDirection = FlowDirection.RightToLeft, Dock = DockStyle.Bottom, AutoSize = true, Padding = new Padding(0, 16, 0, 0) };
        var btnCancel = new Button { Text = "ยกเลิก", Width = 90, Height = 32, DialogResult = DialogResult.Cancel };
        var btnOk = new Button { Text = "สร้างงวด", Width = 100, Height = 32, BackColor = AppTheme.Primary, ForeColor = Color.White, FlatStyle = FlatStyle.Flat };
        btnOk.FlatAppearance.BorderSize = 0;
        btnOk.Click += (_, _) =>
        {
            if (string.IsNullOrWhiteSpace(PeriodCode))
            {
                _errorProvider.SetError(_txtCode, "กรุณาระบุรหัสงวด");
                return;
            }
            DialogResult = DialogResult.OK;
            Close();
        };
        btns.Controls.Add(btnCancel);
        btns.Controls.Add(btnOk);

        layout.SetColumnSpan(btns, 2);
        layout.Controls.Add(btns, 0, 2);

        Controls.Add(layout);
        AcceptButton = btnOk;
        CancelButton = btnCancel;
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) _errorProvider.Dispose();
        base.Dispose(disposing);
    }
}
