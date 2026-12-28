using Lotto.Domain.Entities;
using Lotto.Domain.Enums;
using Lotto.Domain.ValueObjects;

namespace Lotto.Domain.Services;

public sealed record PrizeModeSummary(
    string ModeName,
    decimal TotalSell,
    decimal WinKeep,
    decimal WinSend,
    decimal WinTotal,
    decimal TotalSend,
    decimal NetSend,
    decimal TotalKeep,
    decimal Profit,
    decimal NetProfitWithToadAdj);

public sealed record PrizeTypeBreakdown(
    BetType BetType,
    IReadOnlyList<string> WinningNumbers,
    PrizeModeSummary AllIn,
    PrizeModeSummary Formula1,
    PrizeModeSummary Formula2,
    PrizeModeSummary Formula3);

public sealed record PrizeSettlementResult(
    DrawResults Results,
    decimal ToadAdjustment,
    PrizeModeSummary OverallAllIn,
    PrizeModeSummary OverallFormula1,
    PrizeModeSummary OverallFormula2,
    PrizeModeSummary OverallFormula3,
    IReadOnlyList<PrizeTypeBreakdown> Breakdowns);

/// <summary>
/// Evaluates the 12 winning slots across All-In and Formulas 1–3, plus MaxCase stress testing.
/// </summary>
public sealed class PrizeSettlementEngine
{
    public PrizeSettlementResult Calculate(
        DrawResults results,
        IReadOnlyDictionary<BetType, RiskCutReport> reports,
        decimal toadAdjustment)
    {
        var breakdowns = new List<PrizeTypeBreakdown>(6);

        decimal allSell = 0m, allWin = 0m, allProfit = 0m;
        decimal f1WinKeep = 0m, f1WinSend = 0m, f1Send = 0m, f1Keep = 0m, f1Profit = 0m;
        decimal f2WinKeep = 0m, f2WinSend = 0m, f2Send = 0m, f2Keep = 0m, f2Profit = 0m;
        decimal f3WinKeep = 0m, f3WinSend = 0m, f3Send = 0m, f3Keep = 0m, f3Profit = 0m;

        foreach (var betType in BetTypeExtensions.CutEligibleTypes)
        {
            var report = reports[betType];
            var winning = GetWinningNumbers(results, betType);
            var lookup = report.Rows.ToDictionary(static r => r.NumberText, StringComparer.Ordinal);

            decimal typeWinAll = 0m;
            decimal typeWinKeep1 = 0m, typeWinSend1 = 0m;
            decimal typeWinKeep2 = 0m, typeWinSend2 = 0m;
            decimal typeWinKeep3 = 0m, typeWinSend3 = 0m;

            foreach (var num in winning)
            {
                if (!lookup.TryGetValue(num, out var row))
                    continue;

                typeWinAll += row.Product;
                typeWinKeep1 += row.CutPayoutF1;
                typeWinSend1 += row.RemainPayoutF1;
                typeWinKeep2 += row.CutPayoutF2;
                typeWinSend2 += row.RemainPayoutF2;
                typeWinKeep3 += row.CutPayoutF3;
                typeWinSend3 += row.RemainPayoutF3;
            }

            decimal adj = betType == BetType.ThreeUp ? toadAdjustment : 0m;

            var sAll = new PrizeModeSummary("รับเองหมด", report.TotalSell, typeWinAll, 0m, typeWinAll, 0m, 0m, report.TotalSell, report.TotalSell - typeWinAll, report.TotalSell - typeWinAll + adj);
            var sF1 = new PrizeModeSummary("สูตร 1", report.TotalSell, typeWinKeep1, typeWinSend1, typeWinAll, report.Formula1.TotalSend, report.Formula1.TotalSend - typeWinSend1, report.Formula1.TotalKeep, report.Formula1.TotalKeep - typeWinKeep1, report.Formula1.TotalKeep - typeWinKeep1 + adj);
            var sF2 = new PrizeModeSummary("สูตร 2", report.TotalSell, typeWinKeep2, typeWinSend2, typeWinAll, report.Formula2.TotalSend, report.Formula2.TotalSend - typeWinSend2, report.Formula2.TotalKeep, report.Formula2.TotalKeep - typeWinKeep2, report.Formula2.TotalKeep - typeWinKeep2 + adj);
            var sF3 = new PrizeModeSummary("สูตร 3", report.TotalSell, typeWinKeep3, typeWinSend3, typeWinAll, report.Formula3.TotalSend, report.Formula3.TotalSend - typeWinSend3, report.Formula3.TotalKeep, report.Formula3.TotalKeep - typeWinKeep3, report.Formula3.TotalKeep - typeWinKeep3 + adj);

            breakdowns.Add(new PrizeTypeBreakdown(betType, winning, sAll, sF1, sF2, sF3));

            allSell += report.TotalSell;
            allWin += typeWinAll;
            allProfit += sAll.Profit;

            f1WinKeep += typeWinKeep1; f1WinSend += typeWinSend1; f1Send += report.Formula1.TotalSend; f1Keep += report.Formula1.TotalKeep; f1Profit += sF1.Profit;
            f2WinKeep += typeWinKeep2; f2WinSend += typeWinSend2; f2Send += report.Formula2.TotalSend; f2Keep += report.Formula2.TotalKeep; f2Profit += sF2.Profit;
            f3WinKeep += typeWinKeep3; f3WinSend += typeWinSend3; f3Send += report.Formula3.TotalSend; f3Keep += report.Formula3.TotalKeep; f3Profit += sF3.Profit;
        }

        return new PrizeSettlementResult(
            results,
            toadAdjustment,
            new PrizeModeSummary("รับเองหมด", allSell, allWin, 0m, allWin, 0m, 0m, allSell, allProfit, allProfit + toadAdjustment),
            new PrizeModeSummary("สูตร 1", allSell, f1WinKeep, f1WinSend, allWin, f1Send, f1Send - f1WinSend, f1Keep, f1Profit, f1Profit + toadAdjustment),
            new PrizeModeSummary("สูตร 2", allSell, f2WinKeep, f2WinSend, allWin, f2Send, f2Send - f2WinSend, f2Keep, f2Profit, f2Profit + toadAdjustment),
            new PrizeModeSummary("สูตร 3", allSell, f3WinKeep, f3WinSend, allWin, f3Send, f3Send - f3WinSend, f3Keep, f3Profit, f3Profit + toadAdjustment),
            breakdowns);
    }

    /// <summary>
    /// Computes worst-case winning numbers matching Module9.maxcase.
    /// </summary>
    public DrawResults FindMaxCase(IReadOnlyDictionary<BetType, RiskCutReport> reports)
    {
        var twoUp = reports[BetType.TwoUp].Rows[0].NumberText;
        var twoDown = reports[BetType.TwoDown].Rows[0].NumberText;
        var threeUp = reports[BetType.ThreeUp].Rows[0].NumberText;
        var td = reports[BetType.ThreeDown].Rows;

        return new DrawResults(
            TwoUp: twoUp,
            TwoDown: twoDown,
            ThreeUp: threeUp,
            ThreeDown1: td.Count > 0 ? td[0].NumberText : "-",
            ThreeDown2: td.Count > 1 ? td[1].NumberText : "-",
            ThreeDown3: td.Count > 2 ? td[2].NumberText : "-",
            ThreeDown4: td.Count > 3 ? td[3].NumberText : "-",
            RunTwo1: twoUp[0].ToString(),
            RunTwo2: twoUp[1].ToString(),
            RunThree1: threeUp[0].ToString(),
            RunThree2: threeUp[1].ToString(),
            RunThree3: threeUp[2].ToString());
    }

    public static IReadOnlyList<string> GetWinningNumbers(DrawResults results, BetType betType)
    {
        int digitLen = betType.DigitLength();
        string?[] raw = betType switch
        {
            BetType.TwoUp => [results.TwoUp],
            BetType.TwoDown => [results.TwoDown],
            BetType.ThreeUp => [results.ThreeUp],
            BetType.ThreeDown => [results.ThreeDown1, results.ThreeDown2, results.ThreeDown3, results.ThreeDown4],
            BetType.RunTwo => [results.RunTwo1, results.RunTwo2],
            BetType.RunThree => [results.RunThree1, results.RunThree2, results.RunThree3],
            _ => []
        };

        var list = new List<string>(raw.Length);
        foreach (var item in raw)
        {
            if (DrawResults.IsSet(item) && LotteryNumber.TryParse(item, digitLen, out var ln, out _))
                list.Add(ln.Value);
        }
        return list;
    }
}
