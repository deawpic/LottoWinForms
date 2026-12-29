package com.lotto.data.excel

import com.lotto.domain.service.CustomerLedgerReport
import com.lotto.domain.service.PrizeSettlementResult
import com.lotto.domain.service.RiskCutReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Lightweight zero-POI OOXML (.xlsx) writer with formula-injection protection.
 */
object OoxmlXlsxExporter {

    private fun fmt(v: BigDecimal): String =
        v.setScale(2, RoundingMode.HALF_UP).toPlainString()

    suspend fun writeCutReport(report: RiskCutReport, out: OutputStream) = withContext(Dispatchers.IO) {
        val rows = mutableListOf<List<String>>()
        rows.add(listOf("รายงานตัดส่ง: ${report.betType.thaiLabel}", "Rank=${report.rank}", "Rate=${report.baseRate}", "TotalSell=${fmt(report.totalSell)}"))
        rows.add(listOf("สูตร 1", "Cut=${fmt(report.formula1.cutLimit)}", "Keep=${fmt(report.formula1.totalKeep)}", "Send=${fmt(report.formula1.totalSend)}", "Min=${fmt(report.formula1.minIncomeWithAdj)}", "Max=${fmt(report.formula1.maxIncomeWithAdj)}"))
        rows.add(listOf("สูตร 2", "Cut=${fmt(report.formula2.cutLimit)}", "Keep=${fmt(report.formula2.totalKeep)}", "Send=${fmt(report.formula2.totalSend)}", "Min=${fmt(report.formula2.minIncomeWithAdj)}", "Max=${fmt(report.formula2.maxIncomeWithAdj)}"))
        rows.add(listOf("สูตร 3", "Cut=${fmt(report.formula3.cutLimit)}", "Keep=${fmt(report.formula3.totalKeep)}", "Send=${fmt(report.formula3.totalSend)}", "Min=${fmt(report.formula3.minIncomeWithAdj)}", "Max=${fmt(report.formula3.maxIncomeWithAdj)}"))
        rows.add(listOf("อันดับ", "เลข", "ยอดขาย", "อัตราจ่าย", "Keep F1", "Send F1", "Keep F2", "Send F2", "Keep F3", "Send F3"))
        for (r in report.rows) {
            rows.add(
                listOf(
                    r.rank.toString(),
                    r.numberText,
                    fmt(r.sell),
                    fmt(r.effectiveRate),
                    fmt(r.keepF1),
                    fmt(r.sendF1),
                    fmt(r.keepF2),
                    fmt(r.sendF2),
                    fmt(r.keepF3),
                    fmt(r.sendF3),
                ),
            )
        }
        writeSingleSheetXlsx("CUT_REPORT", rows, out)
    }

    suspend fun writePrizeReport(result: PrizeSettlementResult, out: OutputStream) = withContext(Dispatchers.IO) {
        val rows = mutableListOf<List<String>>()
        rows.add(listOf("สรุปผลรางวัลและกำไร-ขาดทุน", "ToadAdj=${fmt(result.toadAdjustment)}"))
        rows.add(listOf("โหมด", "ยอดขายรวม", "ถูกรับเอง", "ถูกตัดส่ง", "ส่งสุทธิ", "ยอดเก็บ", "กำไร", "กำไรสุทธิ(+โต๊ด)"))
        listOf(result.overallAllIn, result.overallFormula1, result.overallFormula2, result.overallFormula3).forEach { s ->
            rows.add(listOf(s.modeName, fmt(s.totalSell), fmt(s.winKeep), fmt(s.winSend), fmt(s.netSend), fmt(s.totalKeep), fmt(s.profit), fmt(s.netProfitWithToadAdj)))
        }
        rows.add(emptyList())
        rows.add(listOf("ประเภท", "เลขที่ออก", "กำไรรับเอง", "กำไรสูตร 1", "กำไรสูตร 2", "กำไรสูตร 3"))
        for (b in result.breakdowns) {
            rows.add(
                listOf(
                    b.betType.thaiLabel,
                    b.winningNumbers.joinToString(",").ifBlank { "-" },
                    fmt(b.allIn.profit),
                    fmt(b.formula1.profit),
                    fmt(b.formula2.profit),
                    fmt(b.formula3.profit),
                ),
            )
        }
        writeSingleSheetXlsx("PRIZE_REPORT", rows, out)
    }

    suspend fun writeCustomerLedger(report: CustomerLedgerReport, out: OutputStream) = withContext(Dispatchers.IO) {
        val rows = mutableListOf<List<String>>()
        rows.add(listOf("สรุปยอดหนี้และรางวัลรายลูกค้า", "ยอดซื้อรวม=${fmt(report.totalPurchaseAll)}", "จ่ายรางวัลรวม=${fmt(report.totalPayoutAll)}", "คงเหลือสุทธิ=${fmt(report.netOverall)}"))
        rows.add(listOf("ชื่อลูกค้า", "ยอดซื้อ", "ถูกรางวัล", "สุทธิ (+เก็บ / -จ่าย)"))
        for (r in report.rows) {
            rows.add(listOf(r.customerName, fmt(r.totalPurchase), fmt(r.totalPayout), fmt(r.netBalance)))
        }
        writeSingleSheetXlsx("CUSTOMER_LEDGER", rows, out)
    }

    private fun writeSingleSheetXlsx(sheetName: String, rows: List<List<String>>, out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            fun put(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>""",
            )

            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""",
            )

            put(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>""",
            )

            val safeName = ExcelSafety.escapeXml(sheetName.take(31))
            put(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets><sheet name="$safeName" sheetId="1" r:id="rId1"/></sheets>
</workbook>""",
            )

            val sheetXml = buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                rows.forEachIndexed { rIdx, cols ->
                    val rNum = rIdx + 1
                    append("""<row r="$rNum">""")
                    cols.forEachIndexed { cIdx, rawVal ->
                        val ref = "${colIndexToLetters(cIdx + 1)}$rNum"
                        val safe = ExcelSafety.escapeXml(ExcelSafety.sanitizeCellText(rawVal))
                        append("""<c r="$ref" t="inlineStr"><is><t>$safe</t></is></c>""")
                    }
                    append("</row>")
                }
                append("</sheetData></worksheet>")
            }
            put("xl/worksheets/sheet1.xml", sheetXml)
        }
    }

    private fun colIndexToLetters(colIndex: Int): String {
        var c = colIndex
        val sb = StringBuilder()
        while (c > 0) {
            val rem = (c - 1) % 26
            sb.append(('A'.code + rem).toChar())
            c = (c - 1) / 26
        }
        return sb.reverse().toString()
    }
}
