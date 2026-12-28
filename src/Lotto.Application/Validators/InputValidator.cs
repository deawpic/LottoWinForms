using System.Globalization;
using Lotto.Domain.Enums;
using Lotto.Domain.ValueObjects;

namespace Lotto.Application.Validators;

public static class InputValidator
{
    public static bool TryParsePositiveAmount(string? raw, out decimal amount, out string error)
    {
        amount = 0m;
        if (string.IsNullOrWhiteSpace(raw))
        {
            amount = 0m;
            error = string.Empty;
            return true; // blank treated as 0 (not entered for that column)
        }

        if (!decimal.TryParse(raw.Trim(), NumberStyles.Number, CultureInfo.InvariantCulture, out var parsed))
        {
            error = "กรุณากรอกยอดเงินเป็นตัวเลขที่ถูกต้อง";
            return false;
        }

        if (parsed < 0m)
        {
            error = "ยอดเงินต้องไม่ติดลบ";
            return false;
        }

        if (parsed > 100_000_000m)
        {
            error = "ยอดเงินสูงเกินขีดจำกัดที่อนุญาต";
            return false;
        }

        amount = parsed;
        error = string.Empty;
        return true;
    }

    public static bool TryParseMultiplier(string? raw, out decimal multiplier, out string error)
    {
        multiplier = 0m;
        if (string.IsNullOrWhiteSpace(raw) ||
            !decimal.TryParse(raw.Trim(), NumberStyles.Number, CultureInfo.InvariantCulture, out var parsed))
        {
            error = "กรุณากรอกตัวคูณเลขอั้นเป็นตัวเลข (เช่น 0.5)";
            return false;
        }

        if (parsed < 0m || parsed > 1.0m)
        {
            error = "ตัวคูณเลขอั้นต้องอยู่ระหว่าง 0.0 ถึง 1.0";
            return false;
        }

        multiplier = parsed;
        error = string.Empty;
        return true;
    }

    public static bool TryParseBaseRate(string? raw, out int rate, out string error)
    {
        rate = 0;
        if (string.IsNullOrWhiteSpace(raw) ||
            !int.TryParse(raw.Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var parsed))
        {
            error = "อัตราจ่ายต้องเป็นจำนวนเต็ม";
            return false;
        }

        if (parsed < 0 || parsed > 100_000)
        {
            error = "อัตราจ่ายต้องอยู่ระหว่าง 0 ถึง 100,000";
            return false;
        }

        rate = parsed;
        error = string.Empty;
        return true;
    }

    public static bool TryValidateCustomerName(string? raw, out string normalized, out string error)
    {
        normalized = string.Empty;
        if (string.IsNullOrWhiteSpace(raw))
        {
            error = "กรุณาระบุชื่อลูกค้า";
            return false;
        }

        var trimmed = raw.Trim();
        if (trimmed.Length > 100)
        {
            error = "ชื่อลูกค้าต้องไม่เกิน 100 ตัวอักษร";
            return false;
        }

        normalized = trimmed;
        error = string.Empty;
        return true;
    }

    public static bool TryValidateRank(BetType betType, int rank, out string error)
    {
        int max = betType.NumberSpaceSize();
        if (rank < 1 || rank > max)
        {
            error = $"Rank สำหรับ {betType.ToThaiLabel()} ต้องอยู่ระหว่าง 1 ถึง {max}";
            return false;
        }

        error = string.Empty;
        return true;
    }

    public static bool TryValidatePrizeSlot(string? raw, int digitLength, out string normalized, out string error)
    {
        normalized = "-";
        if (string.IsNullOrWhiteSpace(raw) || raw.Trim() == "-")
        {
            error = string.Empty;
            return true;
        }

        if (!LotteryNumber.TryParse(raw, digitLength, out var num, out error))
            return false;

        normalized = num.Value;
        return true;
    }
}
