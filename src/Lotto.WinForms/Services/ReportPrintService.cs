using System.Drawing;
using System.Drawing.Printing;
using System.Text;
using Lotto.Application.Interfaces;
using Lotto.Domain.Enums;
using Lotto.Domain.Services;

namespace Lotto.WinForms.Services;

/// <summary>
/// Native Windows PrintDocument implementation (zero Excel COM dependency).
/// </summary>
public sealed class ReportPrintService : IReportPrintService
{
    public void PrintRiskCutSummary(RiskCutReport report)
    {
        var sb = new StringBuilder();
        sb.AppendLine($"รายงานตัดส่ง: {report.BetType.ToThaiLabel()} (Rank={report.Rank}, BaseRate={report.BaseRate})");
        sb.AppendLine($"ยอดซื้อรวม: {report.TotalSell:#,##0.00} บาท | Toad Adj: {report.ToadAdjustment:#,##0.00}");
        sb.AppendLine($"สูตร 1: ตัด {report.Formula1.CutLimit:#,##0.00} | รับ {report.Formula1.TotalKeep:#,##0} | ส่ง {report.Formula1.TotalSend:#,##0} | กำไร {report.Formula1.MinIncomeWithAdj:#,##0.00} .. {report.Formula1.MaxIncomeWithAdj:#,##0.00}");
        sb.AppendLine($"สูตร 2: ตัด {report.Formula2.CutLimit:#,##0.00} | รับ {report.Formula2.TotalKeep:#,##0} | ส่ง {report.Formula2.TotalSend:#,##0} | กำไร {report.Formula2.MinIncomeWithAdj:#,##0.00} .. {report.Formula2.MaxIncomeWithAdj:#,##0.00}");
        sb.AppendLine($"สูตร 3: ตัด {report.Formula3.CutLimit:#,##0.00} | รับ {report.Formula3.TotalKeep:#,##0} | ส่ง {report.Formula3.TotalSend:#,##0} | กำไร {report.Formula3.MinIncomeWithAdj:#,##0.00} .. {report.Formula3.MaxIncomeWithAdj:#,##0.00}");
        sb.AppendLine(new string('-', 80));
        sb.AppendLine("อันดับ  เลข     ยอดซื้อ        รับF1/ส่งF1        รับF2/ส่งF2        รับF3/ส่งF3");
        foreach (var r in report.Rows.Take(50))
        {
            sb.AppendLine($"{r.Rank,4}    {r.NumberText,-5}  {r.Sell,10:#,##0.00}   {r.KeepF1,6:#,##0}/{r.SendF1,-6:#,##0}   {r.KeepF2,6:#,##0}/{r.SendF2,-6:#,##0}   {r.KeepF3,6:#,##0}/{r.SendF3,-6:#,##0}");
        }
        ShowPreviewAndPrint(sb.ToString());
    }

    public void PrintPrizeSummary(PrizeSettlementResult result)
    {
        var sb = new StringBuilder();
        sb.AppendLine("รายงานสรุปรางวัล / กำไร-ขาดทุน");
        sb.AppendLine($"รางวัล 2บน:{result.Results.TwoUp} | 2ล่าง:{result.Results.TwoDown} | 3บน:{result.Results.ThreeUp}");
        sb.AppendLine($"3ล่าง: {result.Results.ThreeDown1}, {result.Results.ThreeDown2}, {result.Results.ThreeDown3}, {result.Results.ThreeDown4}");
        sb.AppendLine($"วิ่ง2: {result.Results.RunTwo1}, {result.Results.RunTwo2} | วิ่ง3: {result.Results.RunThree1}, {result.Results.RunThree2}, {result.Results.RunThree3}");
        sb.AppendLine(new string('-', 76));
        foreach (var m in new[] { result.OverallAllIn, result.OverallFormula1, result.OverallFormula2, result.OverallFormula3 })
            sb.AppendLine($"{m.ModeName,-10} | ซื้อ {m.TotalSell,10:#,##0.00} | ถูกรับ {m.WinKeep,10:#,##0.00} | กำไรสุทธิ {m.NetProfitWithToadAdj,10:#,##0.00}");
        ShowPreviewAndPrint(sb.ToString());
    }

    public void PrintCustomerLedger(CustomerLedgerReport report)
    {
        var sb = new StringBuilder();
        sb.AppendLine("รายงานสรุปยอดหนี้ / รางวัลรายลูกค้า");
        sb.AppendLine($"ซื้อรวม: {report.TotalPurchaseAll:#,##0.00} | จ่ายรางวัลรวม: {report.TotalPayoutAll:#,##0.00} | สุทธิ: {report.NetOverall:#,##0.00}");
        sb.AppendLine(new string('-', 76));
        foreach (var r in report.Rows.Take(80))
            sb.AppendLine($"{r.CustomerName,-22} | ซื้อ {r.TotalPurchase,10:#,##0.00} | ถูก {r.TotalPayout,10:#,##0.00} | สุทธิ {r.NetBalance,10:#,##0.00}");
        ShowPreviewAndPrint(sb.ToString());
    }

    private static void ShowPreviewAndPrint(string content)
    {
        using var doc = new PrintDocument();
        using var font = new Font("Consolas", 9.5f);
        int cursor = 0;
        var lines = content.Split('\n');

        doc.BeginPrint += (_, _) => cursor = 0;
        doc.PrintPage += (_, e) =>
        {
            if (e.Graphics is null) return;
            float y = e.MarginBounds.Top;
            float lineHeight = font.GetHeight(e.Graphics) + 2f;

            while (cursor < lines.Length && y + lineHeight <= e.MarginBounds.Bottom)
            {
                e.Graphics.DrawString(lines[cursor].TrimEnd('\r'), font, Brushes.Black, e.MarginBounds.Left, y);
                y += lineHeight;
                cursor++;
            }
            e.HasMorePages = cursor < lines.Length;
        };

        using var preview = new PrintPreviewDialog
        {
            Document = doc,
            Width = 900,
            Height = 700
        };
        preview.ShowDialog();
    }
}
