using Lotto.Domain.Entities;
using Lotto.Domain.Enums;

namespace Lotto.Domain.Services;

public sealed record CustomerLedgerRow(
    long CustomerId,
    string CustomerName,
    decimal TotalPurchase,
    decimal TotalPayout,
    decimal NetBalance); // positive = customer owes house; negative = house owes customer

public sealed record CustomerLedgerReport(
    decimal TotalPurchaseAll,
    decimal TotalPayoutAll,
    decimal TotalReceivable,
    decimal TotalPayable,
    int CustomersToPayCount,
    decimal NetOverall,
    IReadOnlyList<CustomerLedgerRow> Rows);

/// <summary>
/// Builds DBTP/DB customer debt and prize settlement summaries.
/// </summary>
public sealed class CustomerLedgerEngine
{
    public CustomerLedgerReport Calculate(
        IReadOnlyList<BetLine> betLines,
        DrawResults results,
        IReadOnlyDictionary<BetType, int> baseRates,
        IReadOnlyDictionary<string, decimal> twoDigitLimits,
        IReadOnlyDictionary<string, decimal> threeDigitLimits)
    {
        var winningByType = new Dictionary<BetType, HashSet<string>>();
        foreach (var bt in BetTypeExtensions.CutEligibleTypes)
        {
            winningByType[bt] = new HashSet<string>(
                PrizeSettlementEngine.GetWinningNumbers(results, bt),
                StringComparer.Ordinal);
        }

        var map = new Dictionary<long, (string Name, decimal Purchase, decimal Payout)>();
        foreach (var line in betLines)
        {
            if (!map.TryGetValue(line.CustomerId, out var acc))
                acc = (line.CustomerName, 0m, 0m);

            acc.Purchase += line.Amount;

            if (line.BetType != BetType.ThreeToadAdj &&
                winningByType.TryGetValue(line.BetType, out var winners) &&
                winners.Contains(line.NumberText))
            {
                decimal baseRate = baseRates.TryGetValue(line.BetType, out var r)
                    ? r
                    : PayoutCalculator.DefaultBaseRates[line.BetType];
                var limits = line.BetType.DigitLength() == 2 ? twoDigitLimits : line.BetType.DigitLength() == 3 ? threeDigitLimits : null;
                decimal effRate = PayoutCalculator.GetEffectiveRate(line.BetType, line.NumberText, baseRate, limits);
                acc.Payout += line.Amount * effRate;
            }

            map[line.CustomerId] = acc;
        }

        var rows = map
            .Select(static kv => new CustomerLedgerRow(
                kv.Key,
                kv.Value.Name,
                kv.Value.Purchase,
                kv.Value.Payout,
                kv.Value.Purchase - kv.Value.Payout))
            .OrderBy(static r => r.CustomerName, StringComparer.CurrentCultureIgnoreCase)
            .ToList();

        decimal totalPurchase = rows.Sum(static r => r.TotalPurchase);
        decimal totalPayout = rows.Sum(static r => r.TotalPayout);
        decimal totalReceivable = rows.Where(static r => r.NetBalance > 0m).Sum(static r => r.NetBalance);
        decimal totalPayable = rows.Where(static r => r.NetBalance < 0m).Sum(static r => -r.NetBalance);
        int toPayCount = rows.Count(static r => r.NetBalance < 0m);

        return new CustomerLedgerReport(
            totalPurchase,
            totalPayout,
            totalReceivable,
            totalPayable,
            toPayCount,
            totalPurchase - totalPayout,
            rows);
    }
}
