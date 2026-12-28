using Lotto.Domain.Entities;
using Lotto.Domain.Enums;
using Lotto.Domain.ValueObjects;

namespace Lotto.Domain.Services;

public sealed record FormulaResult(
    RiskFormula Formula,
    decimal CutLimit,
    decimal TotalKeep,
    decimal TotalSend,
    decimal MinIncome,
    decimal MaxIncome,
    decimal MinIncomeWithAdj,
    decimal MaxIncomeWithAdj);

public sealed record RiskCutRow(
    int Rank,
    string NumberText,
    decimal Sell,
    decimal EffectiveRate,
    decimal Product,
    decimal CutPayoutF1,
    decimal RemainPayoutF1,
    decimal KeepF1,
    decimal SendF1,
    decimal IncomeF1,
    decimal MaxIncomeF1,
    decimal CutPayoutF2,
    decimal RemainPayoutF2,
    decimal KeepF2,
    decimal SendF2,
    decimal IncomeF2,
    decimal MaxIncomeF2,
    decimal CutPayoutF3,
    decimal RemainPayoutF3,
    decimal KeepF3,
    decimal SendF3,
    decimal IncomeF3,
    decimal MaxIncomeF3);

public sealed record RunComboRow(
    string Combination,
    decimal IncomeF1,
    decimal IncomeF2,
    decimal IncomeF3);

public sealed record RiskCutReport(
    BetType BetType,
    int Rank,
    decimal BaseRate,
    decimal ToadAdjustment,
    decimal TotalSell,
    FormulaResult Formula1,
    FormulaResult Formula2,
    FormulaResult Formula3,
    IReadOnlyList<RiskCutRow> Rows,
    IReadOnlyList<RunComboRow> Combinations);

/// <summary>
/// Pure risk-hedging engine with Exact Excel Parity Mode:
/// keep = decimal.Truncate(cutPayout / effRate), income = totalKeep - cutPayout.
/// Supports all 6 cut sheets: NUM2, NUM2D, NUM3, NUM3D (4-draw min/max), NUM1-2 (45 pairs), NUM1-3 (120 triples).
/// </summary>
public sealed class RiskCutEngine
{
    public RiskCutReport Calculate(
        BetType betType,
        IReadOnlyList<NumberAggregate> aggregates,
        decimal baseRate,
        IReadOnlyDictionary<string, decimal>? limitsForDigitLength,
        int rank,
        decimal toadAdjustment = 0m)
    {
        if (betType is BetType.ThreeToad or BetType.ThreeToadAdj)
            throw new ArgumentException($"Risk cut is not defined for {betType}.", nameof(betType));

        int n = betType.NumberSpaceSize();
        int digitLength = betType.DigitLength();
        if (rank < 1 || rank > n)
            throw new ArgumentOutOfRangeException(nameof(rank), $"Rank must be between 1 and {n} for {betType}.");

        var sellMap = new Dictionary<string, decimal>(aggregates.Count, StringComparer.Ordinal);
        foreach (var agg in aggregates)
        {
            var normalized = LotteryNumber.Normalize(agg.NumberText, digitLength);
            sellMap[normalized] = sellMap.TryGetValue(normalized, out var existing)
                ? existing + agg.TotalSell
                : agg.TotalSell;
        }

        // Build complete number space (00..99, 000..999, or 0..9)
        var baseRows = new List<(string Number, decimal Sell, decimal EffRate, decimal Product)>(n);
        decimal totalSell = 0m;
        for (int i = 0; i < n; i++)
        {
            var numText = LotteryNumber.FromInt(i, digitLength).Value;
            decimal sell = sellMap.TryGetValue(numText, out var s) ? s : 0m;
            decimal effRate = PayoutCalculator.GetEffectiveRate(betType, numText, baseRate, limitsForDigitLength);
            decimal product = sell * effRate;
            totalSell += sell;
            baseRows.Add((numText, sell, effRate, product));
        }

        // Sort product DESC, tie-break number ASC for deterministic parity
        baseRows.Sort(static (a, b) =>
        {
            int cmp = b.Product.CompareTo(a.Product);
            return cmp != 0 ? cmp : string.CompareOrdinal(a.Number, b.Number);
        });

        decimal pivot = baseRows[rank - 1].Product;

        // Formula 1: cut1 = P[r]
        decimal cut1 = pivot;

        // Formula 2: cut2 = SUM(P[r+1..N]) / r + P[r]
        decimal tailSum2 = 0m;
        for (int i = rank; i < n; i++)
            tailSum2 += baseRows[i].Product;
        decimal cut2 = (tailSum2 / rank) + pivot;

        // Formula 3: start index depends on betType (1-based: B+1, 2B+1 for NUM1-2, 3B+1 for NUM1-3)
        int intBase = (int)decimal.Truncate(baseRate);
        int f3Start0Based = betType switch
        {
            BetType.RunTwo => 2 * intBase,
            BetType.RunThree => 3 * intBase,
            _ => intBase
        };

        decimal tailSum3 = 0m;
        if (f3Start0Based >= 0 && f3Start0Based < n)
        {
            for (int i = f3Start0Based; i < n; i++)
                tailSum3 += baseRows[i].Product;
        }
        decimal cut3 = (tailSum3 / rank) + pivot;

        // Compute per-number cut/remain/keep/send
        var c1 = ComputeFormulaArrays(baseRows, cut1);
        var c2 = ComputeFormulaArrays(baseRows, cut2);
        var c3 = ComputeFormulaArrays(baseRows, cut3);

        decimal adjForType = betType == BetType.ThreeUp ? toadAdjustment : 0m;

        var rows = new List<RiskCutRow>(n);
        var combos = new List<RunComboRow>();

        decimal min1, max1, min2, max2, min3, max3;

        if (betType == BetType.ThreeDown)
        {
            var p1 = ComputeThreeDownMinMax(c1.CutPayout, c1.TotalKeep);
            var p2 = ComputeThreeDownMinMax(c2.CutPayout, c2.TotalKeep);
            var p3 = ComputeThreeDownMinMax(c3.CutPayout, c3.TotalKeep);

            for (int i = 0; i < n; i++)
            {
                rows.Add(new RiskCutRow(
                    i + 1, baseRows[i].Number, baseRows[i].Sell, baseRows[i].EffRate, baseRows[i].Product,
                    c1.CutPayout[i], c1.RemainPayout[i], c1.Keep[i], c1.Send[i], p1.MinProf[i], p1.MaxProf[i],
                    c2.CutPayout[i], c2.RemainPayout[i], c2.Keep[i], c2.Send[i], p2.MinProf[i], p2.MaxProf[i],
                    c3.CutPayout[i], c3.RemainPayout[i], c3.Keep[i], c3.Send[i], p3.MinProf[i], p3.MaxProf[i]));
            }

            min1 = p1.MinProf.Min(); max1 = p1.MaxProf.Max();
            min2 = p2.MinProf.Min(); max2 = p2.MaxProf.Max();
            min3 = p3.MinProf.Min(); max3 = p3.MaxProf.Max();
        }
        else if (betType == BetType.RunTwo)
        {
            for (int i = 0; i < n; i++)
            {
                rows.Add(new RiskCutRow(
                    i + 1, baseRows[i].Number, baseRows[i].Sell, baseRows[i].EffRate, baseRows[i].Product,
                    c1.CutPayout[i], c1.RemainPayout[i], c1.Keep[i], c1.Send[i], c1.TotalKeep - c1.CutPayout[i], c1.TotalKeep - c1.CutPayout[i],
                    c2.CutPayout[i], c2.RemainPayout[i], c2.Keep[i], c2.Send[i], c2.TotalKeep - c2.CutPayout[i], c2.TotalKeep - c2.CutPayout[i],
                    c3.CutPayout[i], c3.RemainPayout[i], c3.Keep[i], c3.Send[i], c3.TotalKeep - c3.CutPayout[i], c3.TotalKeep - c3.CutPayout[i]));
            }

            // 45 unique pairs C(10, 2) sorted by number label
            for (int a = 0; a < 10; a++)
            {
                for (int b = a + 1; b < 10; b++)
                {
                    var key = $"{baseRows[a].Number},{baseRows[b].Number}";
                    decimal i1 = c1.TotalKeep - c1.CutPayout[a] - c1.CutPayout[b];
                    decimal i2 = c2.TotalKeep - c2.CutPayout[a] - c2.CutPayout[b];
                    decimal i3 = c3.TotalKeep - c3.CutPayout[a] - c3.CutPayout[b];
                    combos.Add(new RunComboRow(key, i1, i2, i3));
                }
            }

            min1 = combos.Min(static x => x.IncomeF1); max1 = combos.Max(static x => x.IncomeF1);
            min2 = combos.Min(static x => x.IncomeF2); max2 = combos.Max(static x => x.IncomeF2);
            min3 = combos.Min(static x => x.IncomeF3); max3 = combos.Max(static x => x.IncomeF3);
        }
        else if (betType == BetType.RunThree)
        {
            for (int i = 0; i < n; i++)
            {
                rows.Add(new RiskCutRow(
                    i + 1, baseRows[i].Number, baseRows[i].Sell, baseRows[i].EffRate, baseRows[i].Product,
                    c1.CutPayout[i], c1.RemainPayout[i], c1.Keep[i], c1.Send[i], c1.TotalKeep - c1.CutPayout[i], c1.TotalKeep - c1.CutPayout[i],
                    c2.CutPayout[i], c2.RemainPayout[i], c2.Keep[i], c2.Send[i], c2.TotalKeep - c2.CutPayout[i], c2.TotalKeep - c2.CutPayout[i],
                    c3.CutPayout[i], c3.RemainPayout[i], c3.Keep[i], c3.Send[i], c3.TotalKeep - c3.CutPayout[i], c3.TotalKeep - c3.CutPayout[i]));
            }

            // 120 unique triples C(10, 3)
            for (int a = 0; a < 10; a++)
            {
                for (int b = a + 1; b < 10; b++)
                {
                    for (int c = b + 1; c < 10; c++)
                    {
                        var key = $"{baseRows[a].Number},{baseRows[b].Number},{baseRows[c].Number}";
                        decimal i1 = c1.TotalKeep - c1.CutPayout[a] - c1.CutPayout[b] - c1.CutPayout[c];
                        decimal i2 = c2.TotalKeep - c2.CutPayout[a] - c2.CutPayout[b] - c2.CutPayout[c];
                        decimal i3 = c3.TotalKeep - c3.CutPayout[a] - c3.CutPayout[b] - c3.CutPayout[c];
                        combos.Add(new RunComboRow(key, i1, i2, i3));
                    }
                }
            }

            min1 = combos.Min(static x => x.IncomeF1); max1 = combos.Max(static x => x.IncomeF1);
            min2 = combos.Min(static x => x.IncomeF2); max2 = combos.Max(static x => x.IncomeF2);
            min3 = combos.Min(static x => x.IncomeF3); max3 = combos.Max(static x => x.IncomeF3);
        }
        else
        {
            // NUM2, NUM2D, NUM3
            for (int i = 0; i < n; i++)
            {
                decimal i1 = c1.TotalKeep - c1.CutPayout[i] + adjForType;
                decimal i2 = c2.TotalKeep - c2.CutPayout[i] + adjForType;
                decimal i3 = c3.TotalKeep - c3.CutPayout[i] + adjForType;

                rows.Add(new RiskCutRow(
                    i + 1, baseRows[i].Number, baseRows[i].Sell, baseRows[i].EffRate, baseRows[i].Product,
                    c1.CutPayout[i], c1.RemainPayout[i], c1.Keep[i], c1.Send[i], i1, i1,
                    c2.CutPayout[i], c2.RemainPayout[i], c2.Keep[i], c2.Send[i], i2, i2,
                    c3.CutPayout[i], c3.RemainPayout[i], c3.Keep[i], c3.Send[i], i3, i3));
            }

            min1 = rows.Min(static x => x.IncomeF1); max1 = rows.Max(static x => x.IncomeF1);
            min2 = rows.Min(static x => x.IncomeF2); max2 = rows.Max(static x => x.IncomeF2);
            min3 = rows.Min(static x => x.IncomeF3); max3 = rows.Max(static x => x.IncomeF3);
        }

        return new RiskCutReport(
            betType,
            rank,
            baseRate,
            adjForType,
            totalSell,
            new FormulaResult(RiskFormula.Formula1, cut1, c1.TotalKeep, c1.TotalSend, min1 - adjForType, max1 - adjForType, min1, max1),
            new FormulaResult(RiskFormula.Formula2, cut2, c2.TotalKeep, c2.TotalSend, min2 - adjForType, max2 - adjForType, min2, max2),
            new FormulaResult(RiskFormula.Formula3, cut3, c3.TotalKeep, c3.TotalSend, min3 - adjForType, max3 - adjForType, min3, max3),
            rows,
            combos);
    }

    private static (decimal[] CutPayout, decimal[] RemainPayout, decimal[] Keep, decimal[] Send, decimal TotalKeep, decimal TotalSend)
        ComputeFormulaArrays(List<(string Number, decimal Sell, decimal EffRate, decimal Product)> baseRows, decimal cutLimit)
    {
        int n = baseRows.Count;
        var cutPayout = new decimal[n];
        var remainPayout = new decimal[n];
        var keep = new decimal[n];
        var send = new decimal[n];
        decimal totalKeep = 0m;
        decimal totalSend = 0m;

        for (int i = 0; i < n; i++)
        {
            var (_, sell, effRate, product) = baseRows[i];
            decimal cp = cutLimit < product ? cutLimit : product;
            if (cp < 0m) cp = 0m;

            decimal rp = product - cp;
            // Exact Excel Parity Mode: ROUNDDOWN(cutPayout / effRate, 0)
            decimal k = effRate > 0m ? decimal.Truncate(cp / effRate) : 0m;
            if (k > sell) k = sell;
            decimal s = sell - k;

            cutPayout[i] = cp;
            remainPayout[i] = rp;
            keep[i] = k;
            send[i] = s;
            totalKeep += k;
            totalSend += s;
        }

        return (cutPayout, remainPayout, keep, send, totalKeep, totalSend);
    }

    private static (decimal[] MinProf, decimal[] MaxProf) ComputeThreeDownMinMax(decimal[] cutPayout, decimal totalKeep)
    {
        int n = cutPayout.Length;
        var minProf = new decimal[n];
        var maxProf = new decimal[n];

        // Since baseRows is sorted by Product DESC, sort a copy of cutPayout DESC for exact top-4 / bottom-4
        var sortedDesc = (decimal[])cutPayout.Clone();
        Array.Sort(sortedDesc, static (a, b) => b.CompareTo(a));

        decimal top4 = sortedDesc[0] + sortedDesc[1] + sortedDesc[2] + sortedDesc[3];
        decimal top3 = sortedDesc[0] + sortedDesc[1] + sortedDesc[2];
        decimal bot4 = sortedDesc[n - 1] + sortedDesc[n - 2] + sortedDesc[n - 3] + sortedDesc[n - 4];
        decimal bot3 = sortedDesc[n - 1] + sortedDesc[n - 2] + sortedDesc[n - 3];

        // Map threshold for overlap exclusion
        decimal fourthHighest = sortedDesc[3];
        decimal fourthLowest = sortedDesc[n - 4];
        int highCount = 0;
        int lowCount = 0;

        for (int i = 0; i < n; i++)
        {
            if (cutPayout[i] >= fourthHighest && highCount < 4)
            {
                minProf[i] = totalKeep - top4;
                highCount++;
            }
            else
            {
                minProf[i] = totalKeep - top3 - cutPayout[i];
            }
        }

        for (int i = n - 1; i >= 0; i--)
        {
            if (cutPayout[i] <= fourthLowest && lowCount < 4)
            {
                maxProf[i] = totalKeep - bot4;
                lowCount++;
            }
            else
            {
                maxProf[i] = totalKeep - bot3 - cutPayout[i];
            }
        }

        return (minProf, maxProf);
    }
}
