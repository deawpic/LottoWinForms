using System.Globalization;
using ClosedXML.Excel;
using Lotto.Domain.Entities;
using Lotto.Domain.Enums;
using Lotto.Domain.Services;
using Lotto.Infrastructure.Excel;

Console.OutputEncoding = System.Text.Encoding.UTF8;

string xlsmPath = args.Length > 0 ? args[0] : Path.GetFullPath("lotto_v3.xlsm");
if (!File.Exists(xlsmPath))
{
    Console.Error.WriteLine($"FAIL: File not found: {xlsmPath}");
    return 1;
}

Console.WriteLine("=== LottoWinForms Full Parity Audit CLI ===");
Console.WriteLine($"Source: {xlsmPath}");

using var stream = new FileStream(xlsmPath, FileMode.Open, FileAccess.Read, FileShare.ReadWrite);
using var wb = new XLWorkbook(stream);

int failures = 0;
int passes = 0;

void Check(string label, decimal actual, decimal expected, decimal tol = 0.01m)
{
    decimal diff = Math.Abs(actual - expected);
    bool ok = diff <= tol;
    if (ok) passes++;
    else failures++;
    Console.WriteLine($"[{(ok ? "PASS" : "FAIL")}] {label,-36} actual={actual,14:0.####}  expected={expected,14:0.####}  diff={diff:0.####}");
}

// Helper: load bets from SELL sheet starting row 29
(List<NumberAggregate> Aggs, int RowCount, decimal Sum) LoadSellColumn(IXLWorksheet? ws, int numCol, int amtCol, int digits)
{
    var dict = new Dictionary<string, decimal>(StringComparer.Ordinal);
    int rows = 0;
    decimal sum = 0m;
    if (ws is null) return ([], 0, 0m);

    int lastRow = ws.LastRowUsed()?.RowNumber() ?? 28;
    for (int r = 29; r <= lastRow; r++)
    {
        var num = ExcelSafety.NormalizeImportedNumber(ws.Cell(r, numCol), digits);
        if (string.IsNullOrEmpty(num)) continue;
        var amt = ExcelSafety.ReadDecimal(ws.Cell(r, amtCol));
        if (amt <= 0m) continue;
        dict[num] = dict.TryGetValue(num, out var ex) ? ex + amt : amt;
        sum += amt;
        rows++;
    }
    return (dict.Select(kv => new NumberAggregate(kv.Key, kv.Value)).ToList(), rows, sum);
}

// Helper: load limits from RATELIMIT sheet
Dictionary<string, decimal> LoadLimits(IXLWorksheet? ws, int numCol, int rateCol, int digits)
{
    var dict = new Dictionary<string, decimal>(StringComparer.Ordinal);
    if (ws is null) return dict;
    for (int r = 4; r <= 103; r++)
    {
        var num = ExcelSafety.NormalizeImportedNumber(ws.Cell(r, numCol), digits);
        if (string.IsNullOrEmpty(num)) continue;
        dict[num] = ExcelSafety.ReadDecimal(ws.Cell(r, rateCol));
    }
    return dict;
}

// Independent Excel-formula oracle for verifying sheets whose cached values in lotto_v3.xlsm are 0
static (decimal Cut1, decimal Cut2, decimal Cut3,
        decimal Keep1, decimal Keep2, decimal Keep3,
        decimal Send1, decimal Send2, decimal Send3,
        decimal Min1, decimal Max1, decimal Min2, decimal Max2, decimal Min3, decimal Max3)
    ExcelFormulaOracle(
        int spaceSize, int digits, decimal baseRate, int rank,
        IReadOnlyList<NumberAggregate> aggs,
        IReadOnlyDictionary<string, decimal>? limits,
        bool isThreeDown, int runComboSize, decimal toadAdj = 0m)
{
    var sellMap = aggs.GroupBy(x => x.NumberText).ToDictionary(g => g.Key, g => g.Sum(x => x.TotalSell));
    var rows = new List<(string Num, decimal Sell, decimal Rate, decimal Prod)>(spaceSize);
    for (int i = 0; i < spaceSize; i++)
    {
        string num = i.ToString(CultureInfo.InvariantCulture).PadLeft(digits, '0');
        decimal sell = sellMap.GetValueOrDefault(num, 0m);
        decimal rate = limits is not null && limits.TryGetValue(num, out var m) ? baseRate * m : baseRate;
        rows.Add((num, sell, rate, sell * rate));
    }
    rows.Sort((a, b) => b.Prod != a.Prod ? b.Prod.CompareTo(a.Prod) : string.CompareOrdinal(a.Num, b.Num));

    decimal pivot = rows[rank - 1].Prod;
    decimal cut1 = pivot;
    decimal sum2 = 0m;
    for (int i = rank; i < spaceSize; i++) sum2 += rows[i].Prod;
    decimal cut2 = (sum2 / rank) + pivot;

    int f3Start = runComboSize > 0 ? runComboSize * (int)baseRate : (int)baseRate;
    decimal sum3 = 0m;
    for (int i = f3Start; i < spaceSize; i++) sum3 += rows[i].Prod;
    decimal cut3 = (sum3 / rank) + pivot;

    static (decimal[] Cp, decimal TotKeep, decimal TotSend) Eval(List<(string Num, decimal Sell, decimal Rate, decimal Prod)> rs, decimal cut)
    {
        var cp = new decimal[rs.Count];
        decimal tk = 0m, ts = 0m;
        for (int i = 0; i < rs.Count; i++)
        {
            decimal c = Math.Min(cut, rs[i].Prod);
            decimal k = rs[i].Rate > 0m ? decimal.Truncate(c / rs[i].Rate) : 0m;
            if (k > rs[i].Sell) k = rs[i].Sell;
            cp[i] = c;
            tk += k;
            ts += rs[i].Sell - k;
        }
        return (cp, tk, ts);
    }

    var e1 = Eval(rows, cut1);
    var e2 = Eval(rows, cut2);
    var e3 = Eval(rows, cut3);

    static (decimal MinP, decimal MaxP) MinMax(decimal[] cp, decimal tk, bool is3D, int combo, decimal adj)
    {
        int n = cp.Length;
        if (is3D)
        {
            var s = (decimal[])cp.Clone();
            Array.Sort(s, (a, b) => b.CompareTo(a));
            return (tk - (s[0] + s[1] + s[2] + s[3]), tk - (s[n - 1] + s[n - 2] + s[n - 3] + s[n - 4]));
        }
        if (combo == 2)
        {
            var vals = new List<decimal>(45);
            for (int a = 0; a < 10; a++)
                for (int b = a + 1; b < 10; b++)
                    vals.Add(tk - cp[a] - cp[b]);
            return (vals.Min(), vals.Max());
        }
        if (combo == 3)
        {
            var vals = new List<decimal>(120);
            for (int a = 0; a < 10; a++)
                for (int b = a + 1; b < 10; b++)
                    for (int c = b + 1; c < 10; c++)
                        vals.Add(tk - cp[a] - cp[b] - cp[c]);
            return (vals.Min(), vals.Max());
        }
        return (cp.Select(c => tk - c + adj).Min(), cp.Select(c => tk - c + adj).Max());
    }

    var mm1 = MinMax(e1.Cp, e1.TotKeep, isThreeDown, runComboSize, toadAdj);
    var mm2 = MinMax(e2.Cp, e2.TotKeep, isThreeDown, runComboSize, toadAdj);
    var mm3 = MinMax(e3.Cp, e3.TotKeep, isThreeDown, runComboSize, toadAdj);
    return (cut1, cut2, cut3, e1.TotKeep, e2.TotKeep, e3.TotKeep, e1.TotSend, e2.TotSend, e3.TotSend,
        mm1.MinP, mm1.MaxP, mm2.MinP, mm2.MaxP, mm3.MinP, mm3.MaxP);
}

wb.Worksheets.TryGetWorksheet("SELL", out var wsSell);
wb.Worksheets.TryGetWorksheet("RATELIMIT", out var wsRate);

var limits2 = LoadLimits(wsRate, 5, 6, 2);
var limits3 = LoadLimits(wsRate, 8, 9, 3);
Console.WriteLine($"Loaded RATELIMIT: 2D={limits2.Count}, 3D={limits3.Count}");

var engine = new RiskCutEngine();
var prizeEngine = new PrizeSettlementEngine();

// 1. NUM2 (cached Excel values in lotto_v3.xlsm)
Console.WriteLine("\n--- [1] NUM2 (Real SELL!B29:D + Excel Cached Oracle) ---");
var (twoUpAgg, twoUpRows, twoUpSum) = LoadSellColumn(wsSell, 2, 3, 2);
var rNum2 = engine.Calculate(BetType.TwoUp, twoUpAgg, 60m, limits2, 45, 0m);
Console.WriteLine($"Loaded TWO_UP: {twoUpRows} rows, totalSell = {twoUpSum.ToString("#,##0.00", CultureInfo.InvariantCulture)}");

Check("NUM2 TotalSell", rNum2.TotalSell, 8645m);
Check("NUM2 F1 CutLimit", rNum2.Formula1.CutLimit, 4740m);
Check("NUM2 F2 CutLimit", rNum2.Formula2.CutLimit, 8553.3333m);
Check("NUM2 F3 CutLimit", rNum2.Formula3.CutLimit, 7142m);
Check("NUM2 F1 TotalKeep", rNum2.Formula1.TotalKeep, 7104m);
Check("NUM2 F2 TotalKeep", rNum2.Formula2.TotalKeep, 8609m);
Check("NUM2 F3 TotalKeep", rNum2.Formula3.TotalKeep, 8376m);
Check("NUM2 F1 TotalSend", rNum2.Formula1.TotalSend, 1541m);
Check("NUM2 F2 TotalSend", rNum2.Formula2.TotalSend, 36m);
Check("NUM2 F3 TotalSend", rNum2.Formula3.TotalSend, 269m);
Check("NUM2 F1 MinIncome", rNum2.Formula1.MinIncome, 2364m);
Check("NUM2 F2 MinIncome", rNum2.Formula2.MinIncome, 55.6667m);
Check("NUM2 F3 MinIncome", rNum2.Formula3.MinIncome, 1234m);
Check("NUM2 F1 MaxIncome", rNum2.Formula1.MaxIncome, 5904m);
Check("NUM2 F2 MaxIncome", rNum2.Formula2.MaxIncome, 7409m);
Check("NUM2 F3 MaxIncome", rNum2.Formula3.MaxIncome, 7176m);
var row00 = rNum2.Rows.First(r => r.NumberText == "00");
Check("NUM2 Sample 00 F1 Keep", row00.KeepF1, 79m);
Check("NUM2 Sample 00 F1 Send", row00.SendF1, 71m);
Check("NUM2 Sample 00 F2 Keep", row00.KeepF2, 142m);
Check("NUM2 Sample 00 F2 Send", row00.SendF2, 8m);
Check("NUM2 Sample 00 F3 Keep", row00.KeepF3, 119m);
Check("NUM2 Sample 00 F3 Send", row00.SendF3, 31m);

// 2. NUM2D (Real SELL!F29:H; Excel cached values are 0 -> verify against exact Excel formula oracle)
Console.WriteLine("\n--- [2] NUM2D (Real SELL!F29:H + Formula Oracle; sheet cache is 0) ---");
var (twoDownAgg, twoDownRows, twoDownSum) = LoadSellColumn(wsSell, 6, 7, 2);
var rNum2D = engine.Calculate(BetType.TwoDown, twoDownAgg, 60m, limits2, 69, 0m);
var oNum2D = ExcelFormulaOracle(100, 2, 60m, 69, twoDownAgg, limits2, false, 0);
Console.WriteLine($"Loaded TWO_DOWN: {twoDownRows} rows, totalSell = {twoDownSum.ToString("#,##0.00", CultureInfo.InvariantCulture)}");

Check("NUM2D TotalSell", rNum2D.TotalSell, twoDownSum);
Check("NUM2D F1 CutLimit", rNum2D.Formula1.CutLimit, oNum2D.Cut1);
Check("NUM2D F2 CutLimit", rNum2D.Formula2.CutLimit, oNum2D.Cut2);
Check("NUM2D F3 CutLimit", rNum2D.Formula3.CutLimit, oNum2D.Cut3);
Check("NUM2D F1 TotalKeep", rNum2D.Formula1.TotalKeep, oNum2D.Keep1);
Check("NUM2D F2 TotalKeep", rNum2D.Formula2.TotalKeep, oNum2D.Keep2);
Check("NUM2D F3 TotalKeep", rNum2D.Formula3.TotalKeep, oNum2D.Keep3);
Check("NUM2D F1 TotalSend", rNum2D.Formula1.TotalSend, oNum2D.Send1);
Check("NUM2D F2 TotalSend", rNum2D.Formula2.TotalSend, oNum2D.Send2);
Check("NUM2D F3 TotalSend", rNum2D.Formula3.TotalSend, oNum2D.Send3);
Check("NUM2D F1 MinIncome", rNum2D.Formula1.MinIncome, oNum2D.Min1);
Check("NUM2D F1 MaxIncome", rNum2D.Formula1.MaxIncome, oNum2D.Max1);
Check("NUM2D F2 MinIncome", rNum2D.Formula2.MinIncome, oNum2D.Min2);
Check("NUM2D F2 MaxIncome", rNum2D.Formula2.MaxIncome, oNum2D.Max2);
Check("NUM2D F3 MinIncome", rNum2D.Formula3.MinIncome, oNum2D.Min3);
Check("NUM2D F3 MaxIncome", rNum2D.Formula3.MaxIncome, oNum2D.Max3);

// 3. NUM3 (Golden Fixture with real 3D RATELIMIT + ToadAdj=40; Excel sheet is 0)
Console.WriteLine("\n--- [3] NUM3 (Golden Fixture + Real 3D Limits + ToadAdj=40) ---");
var threeUpFixture = new List<NumberAggregate>
{
    new("000", 50m), new("111", 80m), new("123", 120m), new("338", 20m),
    new("383", 20m), new("833", 20m), new("459", 90m), new("743", 60m),
    new("912", 40m), new("999", 10m)
};
for (int i = 200; i < 950; i++)
    threeUpFixture.Add(new NumberAggregate(i.ToString("000"), (i % 7) + 1m));
decimal toadAdj = 40m;
var rNum3 = engine.Calculate(BetType.ThreeUp, threeUpFixture, 500m, limits3, 699, toadAdj);
var oNum3 = ExcelFormulaOracle(1000, 3, 500m, 699, threeUpFixture, limits3, false, 0, toadAdj);
Check("NUM3 F1 CutLimit", rNum3.Formula1.CutLimit, oNum3.Cut1);
Check("NUM3 F2 CutLimit", rNum3.Formula2.CutLimit, oNum3.Cut2);
Check("NUM3 F3 CutLimit", rNum3.Formula3.CutLimit, oNum3.Cut3);
Check("NUM3 F1 TotalKeep", rNum3.Formula1.TotalKeep, oNum3.Keep1);
Check("NUM3 F2 TotalKeep", rNum3.Formula2.TotalKeep, oNum3.Keep2);
Check("NUM3 F3 TotalKeep", rNum3.Formula3.TotalKeep, oNum3.Keep3);
Check("NUM3 F1 MinIncomeWithAdj", rNum3.Formula1.MinIncomeWithAdj, oNum3.Min1);
Check("NUM3 F1 MaxIncomeWithAdj", rNum3.Formula1.MaxIncomeWithAdj, oNum3.Max1);
Check("NUM3 F2 MinIncomeWithAdj", rNum3.Formula2.MinIncomeWithAdj, oNum3.Min2);
Check("NUM3 F2 MaxIncomeWithAdj", rNum3.Formula2.MaxIncomeWithAdj, oNum3.Max2);
Check("NUM3 F3 MinIncomeWithAdj", rNum3.Formula3.MinIncomeWithAdj, oNum3.Min3);
Check("NUM3 F3 MaxIncomeWithAdj", rNum3.Formula3.MaxIncomeWithAdj, oNum3.Max3);

// 4. NUM3D (4-draw overlap exclusion; Excel sheet is 0)
Console.WriteLine("\n--- [4] NUM3D (Golden Fixture + 4-Draw Min/Max Overlap Exclusion) ---");
var threeDownFixture = new List<NumberAggregate>();
for (int i = 0; i < 850; i++)
    threeDownFixture.Add(new NumberAggregate(i.ToString("000"), (i % 13) * 5m + 10m));
var rNum3D = engine.Calculate(BetType.ThreeDown, threeDownFixture, 120m, limits3, 780, 0m);
var oNum3D = ExcelFormulaOracle(1000, 3, 120m, 780, threeDownFixture, limits3, true, 0);
Check("NUM3D F1 CutLimit", rNum3D.Formula1.CutLimit, oNum3D.Cut1);
Check("NUM3D F2 CutLimit", rNum3D.Formula2.CutLimit, oNum3D.Cut2);
Check("NUM3D F3 CutLimit", rNum3D.Formula3.CutLimit, oNum3D.Cut3);
Check("NUM3D F1 TotalKeep", rNum3D.Formula1.TotalKeep, oNum3D.Keep1);
Check("NUM3D F2 TotalKeep", rNum3D.Formula2.TotalKeep, oNum3D.Keep2);
Check("NUM3D F3 TotalKeep", rNum3D.Formula3.TotalKeep, oNum3D.Keep3);
Check("NUM3D F1 MinProf(4-draw)", rNum3D.Formula1.MinIncome, oNum3D.Min1);
Check("NUM3D F1 MaxProf(4-draw)", rNum3D.Formula1.MaxIncome, oNum3D.Max1);
Check("NUM3D F2 MinProf(4-draw)", rNum3D.Formula2.MinIncome, oNum3D.Min2);
Check("NUM3D F2 MaxProf(4-draw)", rNum3D.Formula2.MaxIncome, oNum3D.Max2);
Check("NUM3D F3 MinProf(4-draw)", rNum3D.Formula3.MinIncome, oNum3D.Min3);
Check("NUM3D F3 MaxProf(4-draw)", rNum3D.Formula3.MaxIncome, oNum3D.Max3);

// 5. NUM1-2 (45 pairs, F3 starts at 2*baseRate+1 = 7)
Console.WriteLine("\n--- [5] NUM1-2 (Golden Fixture + 45 Pairs C(10,2)) ---");
var run2Fixture = Enumerable.Range(0, 10).Select(i => new NumberAggregate(i.ToString(), (i + 1) * 50m)).ToList();
var rNum12 = engine.Calculate(BetType.RunTwo, run2Fixture, 3m, null, 9, 0m);
var oNum12 = ExcelFormulaOracle(10, 1, 3m, 9, run2Fixture, null, false, 2);
Check("NUM1-2 Combo Count", rNum12.Combinations.Count, 45m, 0m);
Check("NUM1-2 F1 CutLimit", rNum12.Formula1.CutLimit, oNum12.Cut1);
Check("NUM1-2 F2 CutLimit", rNum12.Formula2.CutLimit, oNum12.Cut2);
Check("NUM1-2 F3 CutLimit", rNum12.Formula3.CutLimit, oNum12.Cut3);
Check("NUM1-2 F1 TotalKeep", rNum12.Formula1.TotalKeep, oNum12.Keep1);
Check("NUM1-2 F2 TotalKeep", rNum12.Formula2.TotalKeep, oNum12.Keep2);
Check("NUM1-2 F3 TotalKeep", rNum12.Formula3.TotalKeep, oNum12.Keep3);
Check("NUM1-2 F1 MinIncome(pair)", rNum12.Formula1.MinIncome, oNum12.Min1);
Check("NUM1-2 F1 MaxIncome(pair)", rNum12.Formula1.MaxIncome, oNum12.Max1);
Check("NUM1-2 F3 MinIncome(pair)", rNum12.Formula3.MinIncome, oNum12.Min3);
Check("NUM1-2 F3 MaxIncome(pair)", rNum12.Formula3.MaxIncome, oNum12.Max3);

// 6. NUM1-3 (120 triples, F3 starts at 3*baseRate+1 = 7)
Console.WriteLine("\n--- [6] NUM1-3 (Golden Fixture + 120 Triples C(10,3)) ---");
var run3Fixture = Enumerable.Range(0, 10).Select(i => new NumberAggregate(i.ToString(), (i + 1) * 40m)).ToList();
var rNum13 = engine.Calculate(BetType.RunThree, run3Fixture, 2m, null, 8, 0m);
var oNum13 = ExcelFormulaOracle(10, 1, 2m, 8, run3Fixture, null, false, 3);
Check("NUM1-3 Combo Count", rNum13.Combinations.Count, 120m, 0m);
Check("NUM1-3 F1 CutLimit", rNum13.Formula1.CutLimit, oNum13.Cut1);
Check("NUM1-3 F2 CutLimit", rNum13.Formula2.CutLimit, oNum13.Cut2);
Check("NUM1-3 F3 CutLimit", rNum13.Formula3.CutLimit, oNum13.Cut3);
Check("NUM1-3 F1 TotalKeep", rNum13.Formula1.TotalKeep, oNum13.Keep1);
Check("NUM1-3 F2 TotalKeep", rNum13.Formula2.TotalKeep, oNum13.Keep2);
Check("NUM1-3 F3 TotalKeep", rNum13.Formula3.TotalKeep, oNum13.Keep3);
Check("NUM1-3 F1 MinIncome(triple)", rNum13.Formula1.MinIncome, oNum13.Min1);
Check("NUM1-3 F1 MaxIncome(triple)", rNum13.Formula1.MaxIncome, oNum13.Max1);
Check("NUM1-3 F3 MinIncome(triple)", rNum13.Formula3.MinIncome, oNum13.Min3);
Check("NUM1-3 F3 MaxIncome(triple)", rNum13.Formula3.MaxIncome, oNum13.Max3);

// 7. PRIZE (Cached Excel PRIZE(00) + Multi-type 12-slot + MaxCase)
Console.WriteLine("\n--- [7] PRIZE (Cached Excel 00 + Multi-Type 12-Slot + MaxCase) ---");
var num2OnlyReports = BetTypeExtensions.CutEligibleTypes.ToDictionary(
    bt => bt,
    bt => bt == BetType.TwoUp ? rNum2 : engine.Calculate(bt, [], PayoutCalculator.DefaultBaseRates[bt], null, bt.DefaultRank()));
var prize00 = prizeEngine.Calculate(new DrawResults("00", "-", "-", "-", "-", "-", "-", "-", "-", "-", "-", "-"), num2OnlyReports, 0m);
Check("PRIZE(00) AllIn Profit", prize00.OverallAllIn.Profit, -355m);
Check("PRIZE(00) F1 Profit", prize00.OverallFormula1.Profit, 2364m);
Check("PRIZE(00) F2 Profit", prize00.OverallFormula2.Profit, 55.6667m);
Check("PRIZE(00) F3 Profit", prize00.OverallFormula3.Profit, 1234m);

var allReports = new Dictionary<BetType, RiskCutReport>
{
    [BetType.TwoUp] = rNum2,
    [BetType.TwoDown] = rNum2D,
    [BetType.ThreeUp] = rNum3,
    [BetType.ThreeDown] = rNum3D,
    [BetType.RunTwo] = rNum12,
    [BetType.RunThree] = rNum13
};
var maxCase = prizeEngine.FindMaxCase(allReports);
var prizeMax = prizeEngine.Calculate(maxCase, allReports, toadAdj);
decimal sumSellAll = allReports.Values.Sum(r => r.TotalSell);
decimal sumF1Keep = allReports.Values.Sum(r => r.Formula1.TotalKeep);
decimal sumF1Send = allReports.Values.Sum(r => r.Formula1.TotalSend);
Check("PRIZE(MaxCase) TotalSell", prizeMax.OverallAllIn.TotalSell, sumSellAll);
Check("PRIZE(MaxCase) F1 TotalKeep", prizeMax.OverallFormula1.TotalKeep, sumF1Keep);
Check("PRIZE(MaxCase) F1 TotalSend", prizeMax.OverallFormula1.TotalSend, sumF1Send);
Check("PRIZE(MaxCase) F1 NetWithToad", prizeMax.OverallFormula1.NetProfitWithToadAdj, prizeMax.OverallFormula1.Profit + toadAdj);
Check("PRIZE(MaxCase) F1 NetSendEq", prizeMax.OverallFormula1.NetSend, sumF1Send - prizeMax.OverallFormula1.WinSend);

// 8. Legacy Bug Fixes & Expansion
Console.WriteLine("\n--- [8] Expansion & Legacy Bug Fixes ---");
var exp = new NumberExpansionService();
var perm111 = exp.ExpandThreeDigitPerm("111", 10m, 0m);
Check("BugFix 111 perm count", perm111.Count, 1m, 0m);
var door5 = exp.ExpandDoor19("5", 10m, 0m);
Check("Door19(5) count", door5.Count, 19m, 0m);
var toad338 = exp.ExpandThreeDigitWithToad("338", 0m, 100m, 0m, 500m, 100m);
Check("Toad(338,100) adj", toad338.Where(x => x.BetType == BetType.ThreeToadAdj).Sum(x => x.Amount), 40m, 0m);
var toad123 = exp.ExpandThreeDigitWithToad("123", 0m, 60m, 0m, 500m, 100m);
Check("Toad(123,60) unique perms", toad123.Count(x => x.BetType == BetType.ThreeUp), 6m, 0m);
// 6 perms * (60 * 100/500 = 12) = 72 booked => residual = 60 - 72 = -12
Check("Toad(123,60) adj", toad123.Where(x => x.BetType == BetType.ThreeToadAdj).Sum(x => x.Amount), -12m, 0m);

Console.WriteLine($"\n--- Result: {passes} PASS, {failures} FAIL ({(failures == 0 ? "ALL PARITY CHECKS PASSED" : "HAS FAILURES")}) ---");
return failures == 0 ? 0 : 2;
