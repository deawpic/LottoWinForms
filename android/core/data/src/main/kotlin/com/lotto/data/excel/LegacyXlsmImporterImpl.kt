package com.lotto.data.excel

import android.content.Context
import android.util.Xml
import com.lotto.domain.enums.BetType
import com.lotto.domain.enums.EntryMode
import com.lotto.domain.model.BetLineDraft
import com.lotto.domain.model.ImportSummary
import com.lotto.domain.model.NumberLimit
import com.lotto.domain.model.SlipImportItem
import com.lotto.domain.repository.LegacyXlsmImporter
import com.lotto.domain.repository.LottoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.math.BigDecimal
import java.util.zip.ZipFile

/**
 * Read-only OOXML .xlsm importer (zero Apache POI, zero VBA execution, ZIP bomb + XXE guarded).
 */
class LegacyXlsmImporterImpl(
    private val context: Context,
    private val repository: LottoRepository,
) : LegacyXlsmImporter {

    companion object {
        private const val MAX_ZIP_BYTES = 100L * 1024L * 1024L
        private const val MAX_ENTRY_BYTES = 30L * 1024L * 1024L
    }

    override suspend fun import(
        inputStream: InputStream,
        targetPeriodId: Long,
        replaceExistingImports: Boolean,
    ): ImportSummary =
        withContext(Dispatchers.IO) {
            val tempFile = File.createTempFile("import_", ".xlsm", context.cacheDir)
            try {
                // Copy safely with max-size bound
                var totalBytes = 0L
                val buf = ByteArray(8192)
                tempFile.outputStream().use { out ->
                    inputStream.use { input ->
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            totalBytes += r
                            if (totalBytes > MAX_ZIP_BYTES) {
                                throw IllegalArgumentException("ไฟล์ Excel ใหญ่เกินกำหนด (>100 MB)")
                            }
                            out.write(buf, 0, r)
                        }
                    }
                }

                val warnings = mutableListOf<String>()
                var ratesCount = 0
                var limitsCount = 0
                var linesCount = 0

                ZipFile(tempFile).use { zip ->
                    val sharedStrings = readSharedStrings(zip)
                    val sheetPaths = readSheetPaths(zip)

                    // 1. RATELIMIT (optional — single-sheet SELL_import.xlsm has no RATELIMIT)
                    val ratePath = findSheetPath(sheetPaths, "RATELIMIT")
                    if (ratePath != null) {
                        val cells = readSheetCells(zip, ratePath, sharedStrings)
                        val rateRowMap = listOf(
                            3 to BetType.TwoUp,
                            4 to BetType.TwoDown,
                            5 to BetType.ThreeUp,
                            6 to BetType.ThreeDown,
                            7 to BetType.RunTwo,
                            8 to BetType.RunThree,
                            9 to BetType.ThreeToad,
                        )
                        val rates = mutableMapOf<BetType, Int>()
                        for ((rowIdx, bt) in rateRowMap) {
                            val raw = cells[rowIdx]?.get(3) ?: continue
                            val parsed = ExcelSafety.readDecimal(raw).toInt()
                            if (parsed > 0) {
                                rates[bt] = parsed
                                ratesCount++
                            }
                        }
                        if (rates.isNotEmpty()) {
                            repository.savePayoutRates(targetPeriodId, rates)
                        }

                        val limits = mutableListOf<NumberLimit>()
                        for (r in 4..103) {
                            val row = cells[r] ?: continue
                            val num2 = ExcelSafety.normalizeImportedNumber(row[5], 2)
                            if (num2 != null) {
                                val mult = ExcelSafety.readDecimal(row[6])
                                if (mult.compareTo(BigDecimal.ZERO) >= 0 && mult.compareTo(BigDecimal.ONE) <= 0) {
                                    limits.add(NumberLimit(targetPeriodId, 2, num2, mult))
                                }
                            }
                            val num3 = ExcelSafety.normalizeImportedNumber(row[8], 3)
                            if (num3 != null) {
                                val mult = ExcelSafety.readDecimal(row[9])
                                if (mult.compareTo(BigDecimal.ZERO) >= 0 && mult.compareTo(BigDecimal.ONE) <= 0) {
                                    limits.add(NumberLimit(targetPeriodId, 3, num3, mult))
                                }
                            }
                        }
                        repository.replaceNumberLimits(targetPeriodId, limits)
                        limitsCount = limits.size
                    } else {
                        warnings.add("ไม่พบชีต RATELIMIT")
                    }

                    // 2. SELL (all 6 bet groups + TOAD_ADJ) — fallback to sole sheet if renamed
                    val sellPath = findSheetPath(sheetPaths, "SELL")
                        ?: if (sheetPaths.size == 1) sheetPaths.values.first() else null
                    if (sellPath != null) {
                        val cells = readSheetCells(zip, sellPath, sharedStrings)
                        val maxRow = cells.keys.maxOrNull() ?: 28
                        val groups = listOf(
                            Triple(2, 3, 4) to BetType.TwoUp,
                            Triple(6, 7, 8) to BetType.TwoDown,
                            Triple(10, 11, 12) to BetType.ThreeUp,
                            Triple(14, 15, 16) to BetType.ThreeDown,
                            Triple(18, 19, 20) to BetType.RunTwo,
                            Triple(22, 23, 24) to BetType.RunThree,
                        )
                        val slipsByCustomer = LinkedHashMap<String, MutableList<BetLineDraft>>()

                        for ((cols, bt) in groups) {
                            val (numCol, amtCol, custCol) = cols
                            for (r in 29..maxRow) {
                                val row = cells[r] ?: continue
                                val num = ExcelSafety.normalizeImportedNumber(row[numCol], bt.digitLength) ?: continue
                                val amt = ExcelSafety.readDecimal(row[amtCol])
                                if (amt.compareTo(BigDecimal.ZERO) <= 0) continue
                                val cust = row[custCol]?.trim().orEmpty().ifBlank { "นำเข้าจาก Excel" }
                                slipsByCustomer.getOrPut(cust) { mutableListOf() }
                                    .add(BetLineDraft(bt, num, amt))
                            }
                        }

                        // Optional TOAD_ADJ column (Z:AB -> 26, 27, 28)
                        for (r in 29..maxRow) {
                            val row = cells[r] ?: continue
                            val num = ExcelSafety.normalizeImportedNumber(row[26], 3) ?: continue
                            val amt = ExcelSafety.readDecimal(row[27])
                            if (amt.compareTo(BigDecimal.ZERO) == 0) continue
                            val cust = row[28]?.trim().orEmpty().ifBlank { "นำเข้าจาก Excel" }
                            slipsByCustomer.getOrPut(cust) { mutableListOf() }
                                .add(BetLineDraft(BetType.ThreeToadAdj, num, amt))
                        }

                        val slipItems = slipsByCustomer.map { (cust, drafts) ->
                            SlipImportItem(cust, EntryMode.ImportXlsm, "IMPORT_XLSM:${drafts.size}", drafts)
                        }
                        if (replaceExistingImports) {
                            repository.deleteSlipsByEntryMode(targetPeriodId, EntryMode.ImportXlsm)
                        }
                        if (slipItems.isNotEmpty()) {
                            linesCount = repository.bulkImportBets(targetPeriodId, slipItems)
                        }
                    } else {
                        warnings.add("ไม่พบชีต SELL")
                    }
                }

                repository.logAudit(
                    targetPeriodId,
                    "IMPORT_XLSM",
                    "{\"rates\":$ratesCount,\"limits\":$limitsCount,\"lines\":$linesCount}",
                )
                ImportSummary(ratesCount, limitsCount, linesCount, 0, warnings)
            } finally {
                tempFile.delete()
            }
        }

    private fun readSharedStrings(zip: ZipFile): List<String> {
        val entry = zip.getEntry("xl/sharedStrings.xml") ?: return emptyList()
        if (entry.size > MAX_ENTRY_BYTES) return emptyList()
        val parser = newPullParser()
        val result = mutableListOf<String>()
        zip.getInputStream(entry).use { input ->
            parser.setInput(input, "UTF-8")
            var inSi = false
            var inT = false
            val sb = StringBuilder()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "si" -> { inSi = true; sb.setLength(0) }
                        "t" -> if (inSi) inT = true
                    }
                    XmlPullParser.TEXT -> if (inT) sb.append(parser.text)
                    XmlPullParser.END_TAG -> when (parser.name) {
                        "t" -> inT = false
                        "si" -> { inSi = false; result.add(sb.toString()) }
                    }
                }
                event = parser.next()
            }
        }
        return result
    }

    private fun readSheetPaths(zip: ZipFile): Map<String, String> {
        val wbEntry = zip.getEntry("xl/workbook.xml") ?: return emptyMap()
        val relsEntry = zip.getEntry("xl/_rels/workbook.xml.rels") ?: return emptyMap()
        val relMap = mutableMapOf<String, String>()

        val relParser = newPullParser()
        zip.getInputStream(relsEntry).use { input ->
            relParser.setInput(input, "UTF-8")
            var event = relParser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && relParser.name == "Relationship") {
                    val id = relParser.getAttributeValue(null, "Id")
                    val target = relParser.getAttributeValue(null, "Target")?.removePrefix("/")
                    if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                        relMap[id] = if (target.startsWith("xl/")) target else "xl/$target"
                    }
                }
                event = relParser.next()
            }
        }

        val sheetMap = LinkedHashMap<String, String>()
        val wbParser = newPullParser()
        zip.getInputStream(wbEntry).use { input ->
            wbParser.setInput(input, "UTF-8")
            var event = wbParser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && wbParser.name == "sheet") {
                    val name = wbParser.getAttributeValue(null, "name")
                    val rid = wbParser.getAttributeValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id")
                        ?: wbParser.getAttributeValue(null, "r:id")
                    val path = rid?.let { relMap[it] }
                    if (!name.isNullOrBlank() && path != null) {
                        sheetMap[name] = path
                    }
                }
                event = wbParser.next()
            }
        }
        return sheetMap
    }

    private fun readSheetCells(zip: ZipFile, path: String, sharedStrings: List<String>): Map<Int, Map<Int, String>> {
        val entry = zip.getEntry(path) ?: return emptyMap()
        if (entry.size > MAX_ENTRY_BYTES) {
            throw IllegalArgumentException("ชีตมีขนาดใหญ่เกินกำหนด: $path")
        }
        val rows = HashMap<Int, HashMap<Int, String>>()
        val parser = newPullParser()
        zip.getInputStream(entry).use { input ->
            parser.setInput(input, "UTF-8")
            var currentRow = -1
            var currentCol = -1
            var currentType: String? = null
            var inV = false
            var inT = false
            val sb = StringBuilder()

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "row" -> currentRow = parser.getAttributeValue(null, "r")?.toIntOrNull() ?: -1
                        "c" -> {
                            val ref = parser.getAttributeValue(null, "r").orEmpty()
                            currentCol = colLettersToIndex(ref)
                            currentType = parser.getAttributeValue(null, "t")
                            sb.setLength(0)
                        }
                        "v" -> inV = true
                        "t" -> inT = true
                    }
                    XmlPullParser.TEXT -> if (inV || inT) sb.append(parser.text)
                    XmlPullParser.END_TAG -> when (parser.name) {
                        "v" -> inV = false
                        "t" -> inT = false
                        "c" -> {
                            if (currentRow > 0 && currentCol > 0) {
                                val raw = sb.toString()
                                val value = if (currentType == "s") {
                                    val idx = raw.toIntOrNull()
                                    if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                                } else {
                                    raw
                                }
                                if (value.isNotEmpty()) {
                                    rows.getOrPut(currentRow) { HashMap() }[currentCol] = value
                                }
                            }
                            currentCol = -1
                            currentType = null
                        }
                        "row" -> currentRow = -1
                    }
                }
                event = parser.next()
            }
        }
        return rows
    }

    private fun findSheetPath(sheetPaths: Map<String, String>, name: String): String? =
        sheetPaths.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    private fun newPullParser(): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    }

    private fun colLettersToIndex(cellRef: String): Int {
        var col = 0
        for (ch in cellRef) {
            when (ch) {
                in 'A'..'Z' -> col = col * 26 + (ch - 'A' + 1)
                in 'a'..'z' -> col = col * 26 + (ch - 'a' + 1)
                else -> break
            }
        }
        return col
    }
}
