package com.lotto.data.pdf

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.lotto.domain.repository.ReportExporter
import com.lotto.domain.service.CustomerLedgerReport
import com.lotto.domain.service.PrizeSettlementResult
import com.lotto.domain.service.RiskCutReport
import com.lotto.data.excel.OoxmlXlsxExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Generates clean A4 PDF reports with system Thai font rendering via Android PdfDocument.
 */
class ReportExporterImpl : ReportExporter {
    private val pageWidth = 595
    private val pageHeight = 842
    private val margin = 36f

    private fun fmt(v: BigDecimal): String =
        v.setScale(2, RoundingMode.HALF_UP).toPlainString()

    override suspend fun exportCutReportXlsx(report: RiskCutReport, outputStream: OutputStream) =
        OoxmlXlsxExporter.writeCutReport(report, outputStream)

    override suspend fun exportPrizeReportXlsx(result: PrizeSettlementResult, outputStream: OutputStream) =
        OoxmlXlsxExporter.writePrizeReport(result, outputStream)

    override suspend fun exportCustomerLedgerXlsx(report: CustomerLedgerReport, outputStream: OutputStream) =
        OoxmlXlsxExporter.writeCustomerLedger(report, outputStream)

    override suspend fun exportCutReportPdf(report: RiskCutReport, outputStream: OutputStream) {
        val lines = buildList {
            add("รายงานตัดส่ง: ${report.betType.thaiLabel} (อันดับตัด: ${report.rank})")
            add("ยอดขายรวม: ${fmt(report.totalSell)} บาท | อัตราจ่ายพื้นฐาน: ${report.baseRate}")
            add("สูตร 1 | ตัด: ${fmt(report.formula1.cutLimit)} | เก็บ: ${fmt(report.formula1.totalKeep)} | ส่ง: ${fmt(report.formula1.totalSend)}")
            add("สูตร 2 | ตัด: ${fmt(report.formula2.cutLimit)} | เก็บ: ${fmt(report.formula2.totalKeep)} | ส่ง: ${fmt(report.formula2.totalSend)}")
            add("สูตร 3 | ตัด: ${fmt(report.formula3.cutLimit)} | เก็บ: ${fmt(report.formula3.totalKeep)} | ส่ง: ${fmt(report.formula3.totalSend)}")
            add("------------------------------------------------------------")
            add("#   เลข   ยอดขาย     Keep F1   Send F1   Keep F2   Send F2   Keep F3   Send F3")
            for (r in report.rows.filter { it.sell.compareTo(BigDecimal.ZERO) > 0 }) {
                add(
                    "%-3d %-4s %9s %9s %9s %9s %9s %9s %9s".format(
                        r.rank, r.numberText, fmt(r.sell),
                        fmt(r.keepF1), fmt(r.sendF1),
                        fmt(r.keepF2), fmt(r.sendF2),
                        fmt(r.keepF3), fmt(r.sendF3),
                    ),
                )
            }
        }
        writeLinesPdf("LottoAndroid - ${report.betType.thaiLabel}", lines, outputStream)
    }

    override suspend fun exportPrizeReportPdf(result: PrizeSettlementResult, outputStream: OutputStream) {
        val lines = buildList {
            add("สรุปผลรางวัลและกำไร-ขาดทุน (Toad Adj: ${fmt(result.toadAdjustment)})")
            add("------------------------------------------------------------")
            listOf(result.overallAllIn, result.overallFormula1, result.overallFormula2, result.overallFormula3).forEach { s ->
                add("${s.modeName} | ขาย: ${fmt(s.totalSell)} | ถูกรับเอง: ${fmt(s.winKeep)} | ส่งสุทธิ: ${fmt(s.netSend)} | กำไรสุทธิ: ${fmt(s.netProfitWithToadAdj)}")
            }
            add("------------------------------------------------------------")
            add("แยกตามประเภท:")
            for (b in result.breakdowns) {
                val winStr = b.winningNumbers.joinToString(",").ifBlank { "-" }
                add("${b.betType.thaiLabel} [$winStr] | รับเอง: ${fmt(b.allIn.profit)} | F1: ${fmt(b.formula1.profit)} | F2: ${fmt(b.formula2.profit)} | F3: ${fmt(b.formula3.profit)}")
            }
        }
        writeLinesPdf("LottoAndroid - สรุปผลรางวัล", lines, outputStream)
    }

    override suspend fun exportCustomerLedgerPdf(report: CustomerLedgerReport, outputStream: OutputStream) {
        val lines = buildList {
            add("สรุปยอดหนี้และรางวัลรายลูกค้า")
            add("ยอดซื้อรวม: ${fmt(report.totalPurchaseAll)} | จ่ายรางวัลรวม: ${fmt(report.totalPayoutAll)} | คงเหลือสุทธิ: ${fmt(report.netOverall)}")
            add("------------------------------------------------------------")
            for (r in report.rows) {
                add("${r.customerName} | ซื้อ: ${fmt(r.totalPurchase)} | ถูก: ${fmt(r.totalPayout)} | สุทธิ: ${fmt(r.netBalance)}")
            }
        }
        writeLinesPdf("LottoAndroid - ยอดหนี้ลูกค้า", lines, outputStream)
    }

    private suspend fun writeLinesPdf(title: String, lines: List<String>, outputStream: OutputStream) =
        withContext(Dispatchers.IO) {
            val doc = PdfDocument()
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 14f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.DKGRAY
                textSize = 9.5f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            }

            var pageNum = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            var canvas: Canvas = page.canvas
            var y = margin + 16f

            canvas.drawText(title, margin, y, titlePaint)
            y += 22f

            for (line in lines) {
                if (y > pageHeight - margin) {
                    doc.finishPage(page)
                    pageNum++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                    canvas = page.canvas
                    y = margin + 14f
                }
                canvas.drawText(line, margin, y, bodyPaint)
                y += 14f
            }

            doc.finishPage(page)
            outputStream.use { out ->
                doc.writeTo(out)
                out.flush()
            }
            doc.close()
        }
}
