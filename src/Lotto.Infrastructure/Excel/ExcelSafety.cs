using System.Globalization;
using ClosedXML.Excel;

namespace Lotto.Infrastructure.Excel;

public static class ExcelSafety
{
    private static readonly char[] DangerousLeadingChars = ['=', '+', '-', '@', '\t', '\r'];

    /// <summary>
    /// Writes user-controlled text safely as literal text to mitigate Excel formula injection.
    /// </summary>
    public static void SetSafeText(IXLCell cell, string? value)
    {
        var text = value ?? string.Empty;
        if (text.Length > 0 && DangerousLeadingChars.Contains(text[0]))
            text = "'" + text;

        cell.SetValue(text);
        cell.Style.NumberFormat.Format = "@";
    }

    public static string NormalizeImportedNumber(IXLCell cell, int digitLength)
    {
        if (cell.IsEmpty()) return string.Empty;

        string raw;
        if (cell.DataType == XLDataType.Number)
        {
            raw = ((int)Math.Round(cell.GetDouble())).ToString(CultureInfo.InvariantCulture);
        }
        else
        {
            raw = cell.GetString().Trim();
        }

        if (string.IsNullOrWhiteSpace(raw) || raw == "-") return string.Empty;
        if (raw.All(char.IsAsciiDigit) && raw.Length <= digitLength)
            return raw.PadLeft(digitLength, '0');

        return string.Empty;
    }

    public static decimal ReadDecimal(IXLCell cell)
    {
        if (cell.IsEmpty()) return 0m;
        if (cell.DataType == XLDataType.Number)
        {
            var d = cell.GetDouble();
            return double.IsNaN(d) || double.IsInfinity(d) ? 0m : Convert.ToDecimal(d);
        }

        var s = cell.GetString().Trim();
        return decimal.TryParse(s, NumberStyles.Number, CultureInfo.InvariantCulture, out var parsed)
            ? parsed
            : 0m;
    }
}
