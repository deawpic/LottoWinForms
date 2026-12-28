using Lotto.Domain.Entities;
using Lotto.Domain.Enums;
using Lotto.Domain.ValueObjects;

namespace Lotto.Domain.Services;

/// <summary>
/// Expands FSELL rows into concrete bet lines matching Module3 / NG rules.
/// Fixes the legacy triple-digit "111" copy bug via HashSet unique permutations.
/// </summary>
public sealed class NumberExpansionService
{
    public IReadOnlyList<BetLineDraft> ExpandTwoDigit(string rawNumber, decimal upAmount, decimal downAmount)
    {
        var num = LotteryNumber.Normalize(rawNumber, 2);
        var list = new List<BetLineDraft>(2);
        if (upAmount > 0m) list.Add(new BetLineDraft(BetType.TwoUp, num, upAmount));
        if (downAmount > 0m) list.Add(new BetLineDraft(BetType.TwoDown, num, downAmount));
        return list;
    }

    public IReadOnlyList<BetLineDraft> ExpandThreeDigitWithToad(
        string rawNumber,
        decimal upAmount,
        decimal toadAmount,
        decimal downAmount,
        decimal rateThreeUp,
        decimal rateThreeToad)
    {
        var num = LotteryNumber.Normalize(rawNumber, 3);
        var list = new List<BetLineDraft>(8);

        if (upAmount > 0m)
            list.Add(new BetLineDraft(BetType.ThreeUp, num, upAmount));

        if (toadAmount > 0m)
        {
            var perms = GetUniquePermutations(num);
            decimal ratio = rateThreeUp > 0m ? rateThreeToad / rateThreeUp : 0.2m;
            decimal perPerm = decimal.Round(toadAmount * ratio, 4, MidpointRounding.AwayFromZero);

            foreach (var p in perms)
                list.Add(new BetLineDraft(BetType.ThreeUp, p, perPerm));

            decimal bookedTotal = perPerm * perms.Count;
            decimal adjustment = toadAmount - bookedTotal;
            if (adjustment != 0m)
                list.Add(new BetLineDraft(BetType.ThreeToadAdj, num, adjustment));
        }

        if (downAmount > 0m)
            list.Add(new BetLineDraft(BetType.ThreeDown, num, downAmount));

        return list;
    }

    public IReadOnlyList<BetLineDraft> ExpandThreeDigitPerm(string rawNumber, decimal upAmount, decimal downAmount)
    {
        var num = LotteryNumber.Normalize(rawNumber, 3);
        var perms = GetUniquePermutations(num);
        var list = new List<BetLineDraft>(perms.Count * 2);

        if (upAmount > 0m)
        {
            foreach (var p in perms)
                list.Add(new BetLineDraft(BetType.ThreeUp, p, upAmount));
        }

        if (downAmount > 0m)
        {
            foreach (var p in perms)
                list.Add(new BetLineDraft(BetType.ThreeDown, p, downAmount));
        }

        return list;
    }

    public IReadOnlyList<BetLineDraft> ExpandRun(string rawDigit, decimal runTwoAmount, decimal runThreeAmount)
    {
        var digit = LotteryNumber.Normalize(rawDigit, 1);
        var list = new List<BetLineDraft>(2);
        if (runTwoAmount > 0m) list.Add(new BetLineDraft(BetType.RunTwo, digit, runTwoAmount));
        if (runThreeAmount > 0m) list.Add(new BetLineDraft(BetType.RunThree, digit, runThreeAmount));
        return list;
    }

    public IReadOnlyList<BetLineDraft> ExpandDoor19(string rawDigit, decimal upAmount, decimal downAmount)
    {
        var d = LotteryNumber.Normalize(rawDigit, 1)[0];
        var numbers = new HashSet<string>(19);
        for (int i = 0; i <= 9; i++)
        {
            numbers.Add($"{d}{i}");
            numbers.Add($"{i}{d}");
        }

        var ordered = numbers.OrderBy(static x => x, StringComparer.Ordinal).ToList();
        var list = new List<BetLineDraft>(ordered.Count * 2);

        if (upAmount > 0m)
        {
            foreach (var n in ordered)
                list.Add(new BetLineDraft(BetType.TwoUp, n, upAmount));
        }

        if (downAmount > 0m)
        {
            foreach (var n in ordered)
                list.Add(new BetLineDraft(BetType.TwoDown, n, downAmount));
        }

        return list;
    }

    /// <summary>
    /// Returns 1 (triple), 3 (double), or 6 (distinct) unique permutations in deterministic order.
    /// </summary>
    public static IReadOnlyList<string> GetUniquePermutations(string threeDigits)
    {
        var n = LotteryNumber.Normalize(threeDigits, 3);
        char a = n[0], b = n[1], c = n[2];
        var set = new HashSet<string>(6)
        {
            new([a, b, c]),
            new([a, c, b]),
            new([b, a, c]),
            new([b, c, a]),
            new([c, a, b]),
            new([c, b, a])
        };
        return set.OrderBy(static x => x, StringComparer.Ordinal).ToList();
    }
}
