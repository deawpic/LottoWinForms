using ClosedXML.Excel;
using Lotto.Application.Interfaces;
using Lotto.Domain.Enums;
using Lotto.Domain.Services;

namespace Lotto.Infrastructure.Excel;

/// <summary>
/// Pure-managed ClosedXML exporters with formula-injection sanitization and Print Titles ($1:$5).
/// </summary>
public sealed class ExcelExporter : IExcelExporter
{
    public Task ExportCutReportAsync(RiskCutReport report, string outputPath, CancellationToken ct = default) =>
        Task.Run(() =>
        {
            using var wb = new XLWorkbook();
            var ws = wb.Worksheets.Add($"RPT_{report.BetType.ToDbCode()}");

            // Rows 1..5 header (repeated on every printed page via Print Titles $1:$5)
            ws.Cell(1, 1).Value = $"รายงานตัดส่ง: {report.BetType.ToThaiLabel()}";
            ws.Cell(1, 1).Style.Font.Bold = true;
            ws.Cell(1, 1).Style.Font.FontSize = 14;
            ws.Cell(2, 1).Value = $"Rank = {report.Rank} | Base Rate = {report.BaseRate} | ยอดซื้อรวม = {report.TotalSell:#,##0.##} | Toad Adj = {report.ToadAdjustment:#,##0.##}";
            ws.Cell(3, 1).Value = $"สูตร 1: ตัด {report.Formula1.CutLimit:#,##0.00} | รับ {report.Formula1.TotalKeep:#,##0} | ส่ง {report.Formula1.TotalSend:#,##0} | กำไร {report.Formula1.MinIncomeWithAdj:#,##0.00} ถึง {report.Formula1.MaxIncomeWithAdj:#,##0.00}";
            ws.Cell(4, 1).Value = $"สูตร 2: ตัด {report.Formula2.CutLimit:#,##0.00} | รับ {report.Formula2.TotalKeep:#,##0} | ส่ง {report.Formula2.TotalSend:#,##0} | กำไร {report.Formula2.MinIncomeWithAdj:#,##0.00} ถึง {report.Formula2.MaxIncomeWithAdj:#,##0.00}";
            ws.Cell(5, 1).Value = $"สูตร 3: ตัด {report.Formula3.CutLimit:#,##0.00} | รับ {report.Formula3.TotalKeep:#,##0} | ส่ง {report.Formula3.TotalSend:#,##0} | กำไร {report.Formula3.MinIncomeWithAdj:#,##0.00} ถึง {report.Formula3.MaxIncomeWithAdj:#,##0.00}";

            string[] headers =
            [
                "ลำดับ", "เลข", "ยอดซื้อ", "อัตราจ่าย", "ยอดจ่ายเต็ม",
                "รับ F1", "ส่ง F1", "กำไร F1",
                "รับ F2", "ส่ง F2", "กำไร F2",
                "รับ F3", "ส่ง F3", "กำไร F3"
            ];

            for (int c = 0; c < headers.Length; c++)
            {
                var cell = ws.Cell(6, c + 1);
                cell.Value = headers[c];
                cell.Style.Font.Bold = true;
                cell.Style.Fill.BackgroundColor = XLColor.FromHtml("#1F4E78");
                cell.Style.Font.FontColor = XLColor.White;
            }

            int rowIdx = 7;
            foreach (var r in report.Rows)
            {
                ct.ThrowIfCancellationRequested();
                ws.Cell(rowIdx, 1).Value = r.Rank;
                ExcelSafety.SetSafeText(ws.Cell(rowIdx, 2), r.NumberText);
                ws.Cell(rowIdx, 3).Value = r.Sell;
                ws.Cell(rowIdx, 4).Value = r.EffectiveRate;
                ws.Cell(rowIdx, 5).Value = r.Product;
                ws.Cell(rowIdx, 6).Value = r.KeepF1;
                ws.Cell(rowIdx, 7).Value = r.SendF1;
                ws.Cell(rowIdx, 8).Value = r.IncomeF1;
                ws.Cell(rowIdx, 9).Value = r.KeepF2;
                ws.Cell(rowIdx, 10).Value = r.SendF2;
                ws.Cell(rowIdx, 11).Value = r.IncomeF2;
                ws.Cell(rowIdx, 12).Value = r.KeepF3;
                ws.Cell(rowIdx, 13).Value = r.SendF3;
                ws.Cell(rowIdx, 14).Value = r.IncomeF3;
                rowIdx++;
            }

            ws.Range(7, 3, Math.Max(7, rowIdx - 1), 14).Style.NumberFormat.Format = "#,##0.00";
            ws.PageSetup.SetRowsToRepeatAtTop(1, 5);
            ws.Columns().AdjustToContents();

            wb.SaveAs(outputPath);
        }, ct);

    public Task ExportPrizeReportAsync(PrizeSettlementResult result, string outputPath, CancellationToken ct = default) =>
        Task.Run(() =>
        {
            using var wb = new XLWorkbook();
            var ws = wb.Worksheets.Add("PRIZE_REPORT");

            ws.Cell(1, 1).Value = "รายงานสรุปรางวัล / กำไร-ขาดทุน";
            ws.Cell(1, 1).Style.Font.Bold = true;
            ws.Cell(1, 1).Style.Font.FontSize = 14;
            ws.Cell(2, 1).Value = $"2บน:{result.Results.TwoUp} | 2ล่าง:{result.Results.TwoDown} | 3บน:{result.Results.ThreeUp} | 3ล่าง:{result.Results.ThreeDown1},{result.Results.ThreeDown2},{result.Results.ThreeDown3},{result.Results.ThreeDown4} | วิ่ง2:{result.Results.RunTwo1},{result.Results.RunTwo2} | วิ่ง3:{result.Results.RunThree1},{result.Results.RunThree2},{result.Results.RunThree3}";

            string[] headers = ["โหมด", "ยอดซื้อรวม", "ยอดถูกรับ", "ยอดถูกส่ง", "ยอดส่งทั้งหมด", "ยอดส่งสุทธิ", "ยอดรับทั้งหมด", "กำไร", "กำไรสุทธิ (+โต๊ดแปลง)"];
            for (int c = 0; c < headers.Length; c++)
            {
                var cell = ws.Cell(4, c + 1);
                cell.Value = headers[c];
                cell.Style.Font.Bold = true;
                cell.Style.Fill.BackgroundColor = XLColor.FromHtml("#1F4E78");
                cell.Style.Font.FontColor = XLColor.White;
            }

            PrizeModeSummary[] modes = [result.OverallAllIn, result.OverallFormula1, result.OverallFormula2, result.OverallFormula3];
            for (int i = 0; i < modes.Length; i++)
            {
                var m = modes[i];
                int r = 5 + i;
                ExcelSafety.SetSafeText(ws.Cell(r, 1), m.ModeName);
                ws.Cell(r, 2).Value = m.TotalSell;
                ws.Cell(r, 3).Value = m.WinKeep;
                ws.Cell(r, 4).Value = m.WinSend;
                ws.Cell(r, 5).Value = m.TotalSend;
                ws.Cell(r, 6).Value = m.NetSend;
                ws.Cell(r, 7).Value = m.TotalKeep;
                ws.Cell(r, 8).Value = m.Profit;
                ws.Cell(r, 9).Value = m.NetProfitWithToadAdj;
            }

            ws.Range(5, 2, 8, 9).Style.NumberFormat.Format = "#,##0.00";
            ws.Columns().AdjustToContents();
            wb.SaveAs(outputPath);
        }, ct);

    public Task ExportCustomerLedgerAsync(CustomerLedgerReport report, string outputPath, CancellationToken ct = default) =>
        Task.Run(() =>
        {
            using var wb = new XLWorkbook();
            var ws = wb.Worksheets.Add("CUSTOMER_LEDGER");

            ws.Cell(1, 1).Value = "รายงานสรุปยอดหนี้ / รางวัลรายลูกค้า";
            ws.Cell(1, 1).Style.Font.Bold = true;
            ws.Cell(1, 1).Style.Font.FontSize = 14;
            ws.Cell(2, 1).Value = $"ซื้อรวม: {report.TotalPurchaseAll:#,##0.00} | จ่ายรางวัลรวม: {report.TotalPayoutAll:#,##0.00} | สุทธิ: {report.NetOverall:#,##0.00}";

            string[] headers = ["ชื่อลูกค้า", "ยอดซื้อ", "ยอดถูกรางวัล", "ยอดหนี้สุทธิ (+เก็บ/-จ่าย)"];
            for (int c = 0; c < headers.Length; c++)
            {
                var cell = ws.Cell(4, c + 1);
                cell.Value = headers[c];
                cell.Style.Font.Bold = true;
                cell.Style.Fill.BackgroundColor = XLColor.FromHtml("#1F4E78");
                cell.Style.Font.FontColor = XLColor.White;
            }

            int r = 5;
            foreach (var row in report.Rows)
            {
                ct.ThrowIfCancellationRequested();
                ExcelSafety.SetSafeText(ws.Cell(r, 1), row.CustomerName);
                ws.Cell(r, 2).Value = row.TotalPurchase;
                ws.Cell(r, 3).Value = row.TotalPayout;
                ws.Cell(r, 4).Value = row.NetBalance;
                r++;
            }

            ws.Range(5, 2, Math.Max(5, r - 1), 4).Style.NumberFormat.Format = "#,##0.00";
            ws.Columns().AdjustToContents();
            wb.SaveAs(outputPath);
        }, ct);
}
