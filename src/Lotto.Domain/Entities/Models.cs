using Lotto.Domain.Enums;

namespace Lotto.Domain.Entities;

/// <summary>
/// Scaled-integer conversion for exact SQLite STRICT storage (1 baht = 10,000 units).
/// </summary>
public static class MoneyScale
{
    public const long Factor = 10_000L;

    public static long ToScaled(decimal baht) =>
        (long)decimal.Round(baht * Factor, 0, MidpointRounding.AwayFromZero);

    public static decimal FromScaled(long scaled) =>
        scaled / (decimal)Factor;
}

public sealed record DrawPeriod(
    long Id,
    string PeriodCode,
    string Title,
    PeriodStatus Status,
    string CreatedAt,
    string UpdatedAt);

public sealed record PayoutRate(
    long PeriodId,
    BetType BetType,
    int BaseRate,
    string UpdatedAt);

public sealed record NumberLimit(
    long PeriodId,
    int DigitLength,
    string NumberText,
    decimal Multiplier)
{
    public int MultiplierBps => (int)decimal.Round(Multiplier * 10_000m, 0, MidpointRounding.AwayFromZero);
}

public sealed record Customer(
    long Id,
    string Name,
    string Note,
    string CreatedAt);

public sealed record BetSlip(
    long Id,
    long PeriodId,
    long CustomerId,
    string CustomerName,
    EntryMode EntryMode,
    string RawInput,
    string CreatedAt);

public sealed record BetLineDraft(
    BetType BetType,
    string NumberText,
    decimal Amount);

public sealed record BetLine(
    long Id,
    long PeriodId,
    long SlipId,
    long CustomerId,
    string CustomerName,
    BetType BetType,
    string NumberText,
    decimal Amount,
    string CreatedAt);

public sealed record NumberAggregate(
    string NumberText,
    decimal TotalSell);

public sealed record RiskCutConfig(
    long PeriodId,
    BetType BetType,
    int RankValue,
    RiskFormula SelectedFormula,
    string UpdatedAt);

public sealed record DrawResults(
    string? TwoUp,
    string? TwoDown,
    string? ThreeUp,
    string? ThreeDown1,
    string? ThreeDown2,
    string? ThreeDown3,
    string? ThreeDown4,
    string? RunTwo1,
    string? RunTwo2,
    string? RunThree1,
    string? RunThree2,
    string? RunThree3)
{
    public static DrawResults Empty { get; } = new(null, null, null, null, null, null, null, null, null, null, null, null);

    public IReadOnlyList<(string SlotCode, string NumberText)> ToSlotPairs() =>
    [
        ("TWO_UP", NormalizeSlot(TwoUp)),
        ("TWO_DOWN", NormalizeSlot(TwoDown)),
        ("THREE_UP", NormalizeSlot(ThreeUp)),
        ("THREE_DOWN_1", NormalizeSlot(ThreeDown1)),
        ("THREE_DOWN_2", NormalizeSlot(ThreeDown2)),
        ("THREE_DOWN_3", NormalizeSlot(ThreeDown3)),
        ("THREE_DOWN_4", NormalizeSlot(ThreeDown4)),
        ("RUN_TWO_1", NormalizeSlot(RunTwo1)),
        ("RUN_TWO_2", NormalizeSlot(RunTwo2)),
        ("RUN_THREE_1", NormalizeSlot(RunThree1)),
        ("RUN_THREE_2", NormalizeSlot(RunThree2)),
        ("RUN_THREE_3", NormalizeSlot(RunThree3))
    ];

    public static string NormalizeSlot(string? value)
    {
        if (string.IsNullOrWhiteSpace(value))
            return "-";
        var t = value.Trim();
        return t == "-" ? "-" : t;
    }

    public static bool IsSet(string? value) =>
        !string.IsNullOrWhiteSpace(value) && value.Trim() != "-";
}

public sealed record AuditLogEntry(
    long Id,
    long? PeriodId,
    string Action,
    string DetailJson,
    string CreatedAt);
