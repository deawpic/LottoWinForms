namespace Lotto.Domain.Enums;

/// <summary>
/// Lottery bet types matching lotto_v3.xlsm sheets and SQLite CHECK constraints.
/// </summary>
public enum BetType
{
    TwoUp,
    TwoDown,
    ThreeUp,
    ThreeDown,
    RunTwo,
    RunThree,
    ThreeToad,
    ThreeToadAdj
}

public enum RiskFormula
{
    Formula1 = 1,
    Formula2 = 2,
    Formula3 = 3
}

public enum EntryMode
{
    TwoDirect,
    ThreeDirectToad,
    ThreePerm,
    Run,
    Door19,
    ImportXlsm
}

public enum PeriodStatus
{
    Open,
    Settled,
    Archived
}

public static class BetTypeExtensions
{
    public static string ToDbCode(this BetType type) => type switch
    {
        BetType.TwoUp => "TWO_UP",
        BetType.TwoDown => "TWO_DOWN",
        BetType.ThreeUp => "THREE_UP",
        BetType.ThreeDown => "THREE_DOWN",
        BetType.RunTwo => "RUN_TWO",
        BetType.RunThree => "RUN_THREE",
        BetType.ThreeToad => "THREE_TOAD",
        BetType.ThreeToadAdj => "THREE_TOAD_ADJ",
        _ => throw new ArgumentOutOfRangeException(nameof(type), type, null)
    };

    public static BetType ParseDbCode(string code) => code switch
    {
        "TWO_UP" => BetType.TwoUp,
        "TWO_DOWN" => BetType.TwoDown,
        "THREE_UP" => BetType.ThreeUp,
        "THREE_DOWN" => BetType.ThreeDown,
        "RUN_TWO" => BetType.RunTwo,
        "RUN_THREE" => BetType.RunThree,
        "THREE_TOAD" => BetType.ThreeToad,
        "THREE_TOAD_ADJ" => BetType.ThreeToadAdj,
        _ => throw new FormatException($"Unknown bet_type code: '{code}'")
    };

    public static string ToThaiLabel(this BetType type) => type switch
    {
        BetType.TwoUp => "2 ตัวบน",
        BetType.TwoDown => "2 ตัวล่าง",
        BetType.ThreeUp => "3 ตัวบน",
        BetType.ThreeDown => "3 ตัวล่าง",
        BetType.RunTwo => "วิ่ง 2 ตัว",
        BetType.RunThree => "วิ่ง 3 ตัว",
        BetType.ThreeToad => "3 ตัวโต๊ด",
        BetType.ThreeToadAdj => "แปลงโต๊ด (ปรับยอด)",
        _ => type.ToString()
    };

    public static int DigitLength(this BetType type) => type switch
    {
        BetType.TwoUp or BetType.TwoDown => 2,
        BetType.ThreeUp or BetType.ThreeDown or BetType.ThreeToad or BetType.ThreeToadAdj => 3,
        BetType.RunTwo or BetType.RunThree => 1,
        _ => throw new ArgumentOutOfRangeException(nameof(type), type, null)
    };

    public static int NumberSpaceSize(this BetType type) => type switch
    {
        BetType.TwoUp or BetType.TwoDown => 100,
        BetType.ThreeUp or BetType.ThreeDown => 1000,
        BetType.RunTwo or BetType.RunThree => 10,
        _ => throw new ArgumentOutOfRangeException(nameof(type), type, null)
    };

    public static int DefaultRank(this BetType type) => type switch
    {
        BetType.TwoUp => 45,
        BetType.TwoDown => 69,
        BetType.ThreeUp => 699,
        BetType.ThreeDown => 780,
        BetType.RunTwo => 9,
        BetType.RunThree => 8,
        _ => throw new ArgumentOutOfRangeException(nameof(type), type, null)
    };

    public static string ToDbCode(this EntryMode mode) => mode switch
    {
        EntryMode.TwoDirect => "TWO_DIRECT",
        EntryMode.ThreeDirectToad => "THREE_DIRECT_TOAD",
        EntryMode.ThreePerm => "THREE_PERM",
        EntryMode.Run => "RUN",
        EntryMode.Door19 => "DOOR_19",
        EntryMode.ImportXlsm => "IMPORT_XLSM",
        _ => throw new ArgumentOutOfRangeException(nameof(mode), mode, null)
    };

    public static string ToDbCode(this PeriodStatus status) => status switch
    {
        PeriodStatus.Open => "OPEN",
        PeriodStatus.Settled => "SETTLED",
        PeriodStatus.Archived => "ARCHIVED",
        _ => throw new ArgumentOutOfRangeException(nameof(status), status, null)
    };

    public static PeriodStatus ParsePeriodStatus(string code) => code switch
    {
        "OPEN" => PeriodStatus.Open,
        "SETTLED" => PeriodStatus.Settled,
        "ARCHIVED" => PeriodStatus.Archived,
        _ => PeriodStatus.Open
    };

    public static readonly BetType[] CutEligibleTypes =
    [
        BetType.TwoUp,
        BetType.TwoDown,
        BetType.ThreeUp,
        BetType.ThreeDown,
        BetType.RunTwo,
        BetType.RunThree
    ];
}
