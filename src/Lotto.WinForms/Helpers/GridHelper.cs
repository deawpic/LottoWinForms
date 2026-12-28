using System.Reflection;
using System.Windows.Forms;
using Lotto.WinForms.Theme;

namespace Lotto.WinForms.Helpers;

public static class GridHelper
{
    public static void ConfigureStandardGrid(DataGridView grid, bool readOnly = true)
    {
        grid.AllowUserToAddRows = false;
        grid.AllowUserToDeleteRows = false;
        grid.AllowUserToResizeRows = false;
        grid.AutoGenerateColumns = false;
        grid.BackgroundColor = AppTheme.CardBackground;
        grid.BorderStyle = BorderStyle.FixedSingle;
        grid.CellBorderStyle = DataGridViewCellBorderStyle.SingleHorizontal;
        grid.ColumnHeadersBorderStyle = DataGridViewHeaderBorderStyle.Single;
        grid.ColumnHeadersDefaultCellStyle.BackColor = AppTheme.NavBackground;
        grid.ColumnHeadersDefaultCellStyle.ForeColor = System.Drawing.Color.White;
        grid.ColumnHeadersDefaultCellStyle.Font = AppTheme.BoldFont;
        grid.ColumnHeadersHeight = 42;
        grid.ColumnHeadersHeightSizeMode = DataGridViewColumnHeadersHeightSizeMode.DisableResizing;
        grid.EnableHeadersVisualStyles = false;
        grid.DefaultCellStyle.Font = AppTheme.BodyFont;
        grid.DefaultCellStyle.ForeColor = AppTheme.TextPrimary;
        grid.DefaultCellStyle.SelectionBackColor = System.Drawing.Color.FromArgb(219, 234, 254);
        grid.DefaultCellStyle.SelectionForeColor = AppTheme.TextPrimary;
        grid.AlternatingRowsDefaultCellStyle.BackColor = System.Drawing.Color.FromArgb(248, 250, 252);
        grid.GridColor = AppTheme.BorderSubtle;
        grid.ReadOnly = readOnly;
        grid.RowHeadersVisible = false;
        grid.RowTemplate.Height = 35;
        grid.SelectionMode = DataGridViewSelectionMode.FullRowSelect;

        EnableDoubleBuffering(grid);
    }

    public static void EnableDoubleBuffering(DataGridView grid)
    {
        var prop = typeof(DataGridView).GetProperty("DoubleBuffered", BindingFlags.Instance | BindingFlags.NonPublic);
        prop?.SetValue(grid, true, null);
    }

    public static DataGridViewTextBoxColumn AddTextColumn(
        DataGridView grid,
        string dataProperty,
        string header,
        int width,
        DataGridViewContentAlignment align = DataGridViewContentAlignment.MiddleLeft,
        string? format = null)
    {
        var col = new DataGridViewTextBoxColumn
        {
            DataPropertyName = dataProperty,
            HeaderText = header,
            Width = width,
            Name = $"col_{dataProperty}",
            DefaultCellStyle = new DataGridViewCellStyle
            {
                Alignment = align,
                Format = format ?? string.Empty
            }
        };
        grid.Columns.Add(col);
        return col;
    }

    public static void WireFocusHighlight(Control control)
    {
        var normalBg = control.BackColor;
        control.Enter += (_, _) => control.BackColor = AppTheme.FocusHighlight;
        control.Leave += (_, _) => control.BackColor = normalBg;
    }
}
