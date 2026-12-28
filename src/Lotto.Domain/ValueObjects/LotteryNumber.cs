namespace Lotto.Domain.ValueObjects;

/// <summary>
/// Validated zero-padded lottery number string (e.g. "05", "007", "3").
/// Preserves leading zeros across domain, SQLite, and Excel layers.
/// </summary>
public readonly record struct LotteryNumber
{
    public string Value { get; }
    public int DigitLength { get; }

    private LotteryNumber(string value, int digitLength)
    {
        Value = value;
        DigitLength = digitLength;
    }

    public static bool TryParse(string? raw, int digitLength, out LotteryNumber result, out string error)
    {
        result = default;
        if (digitLength is not (1 or 2 or 3))
        {
            error = "จำนวนหลักต้องเป็น 1, 2 หรือ 3 หลัก";
            return false;
        }

        if (string.IsNullOrWhiteSpace(raw))
        {
            error = $"กรุณากรอกเลข {digitLength} หลัก";
            return false;
        }

        var trimmed = raw.Trim();
        if (trimmed.Length > digitLength || !trimmed.All(char.IsAsciiDigit))
        {
            error = $"เลขต้องเป็นตัวเลข 0-9 ไม่เกิน {digitLength} หลัก";
            return false;
        }

        result = new LotteryNumber(trimmed.PadLeft(digitLength, '0'), digitLength);
        error = string.Empty;
        return true;
    }

    public static LotteryNumber FromInt(int number, int digitLength)
    {
        if (digitLength is not (1 or 2 or 3))
            throw new ArgumentOutOfRangeException(nameof(digitLength));

        int max = digitLength switch { 1 => 9, 2 => 99, _ => 999 };
        if (number < 0 || number > max)
            throw new ArgumentOutOfRangeException(nameof(number), $"Number must be between 0 and {max}.");

        return new LotteryNumber(number.ToString().PadLeft(digitLength, '0'), digitLength);
    }

    public static string Normalize(string raw, int digitLength)
    {
        if (!TryParse(raw, digitLength, out var num, out var err))
            throw new FormatException(err);
        return num.Value;
    }

    public override string ToString() => Value;
}
