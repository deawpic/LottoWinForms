using Lotto.Domain.Enums;

namespace Lotto.Domain.Services;

/// <summary>
/// Effective payout rate calculator matching RATELIMIT!B3:C9, E:F, and H:I.
/// </summary>
public static class PayoutCalculator
{
    public static IReadOnlyDictionary<BetType, int> DefaultBaseRates { get; } = new Dictionary<BetType, int>
    {
        [BetType.TwoUp] = 60,
        [BetType.TwoDown] = 60,
        [BetType.ThreeUp] = 500,
        [BetType.ThreeDown] = 120,
        [BetType.RunTwo] = 3,
        [BetType.RunThree] = 2,
        [BetType.ThreeToad] = 100
    };

    public static decimal GetEffectiveRate(
        BetType betType,
        string numberText,
        decimal baseRate,
        IReadOnlyDictionary<string, decimal>? limitsForDigitLength)
    {
        if (betType is BetType.RunTwo or BetType.RunThree)
            return baseRate;

        if (limitsForDigitLength is not null && limitsForDigitLength.TryGetValue(numberText, out decimal multiplier))
            return baseRate * multiplier;

        return baseRate;
    }

    public static decimal GetMultiplier(
        BetType betType,
        string numberText,
        IReadOnlyDictionary<string, decimal>? limitsForDigitLength)
    {
        if (betType is BetType.RunTwo or BetType.RunThree)
            return 1.0m;

        return limitsForDigitLength is not null && limitsForDigitLength.TryGetValue(numberText, out decimal multiplier)
            ? multiplier
            : 1.0m;
    }
}
