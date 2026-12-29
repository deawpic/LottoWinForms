package com.lotto.parity

import com.lotto.domain.enums.BetType
import com.lotto.domain.model.DrawResults
import com.lotto.domain.model.NumberAggregate
import com.lotto.domain.service.NumberExpansionService
import com.lotto.domain.service.PayoutCalculator
import com.lotto.domain.service.PrizeSettlementEngine
import com.lotto.domain.service.RiskCutEngine
import com.lotto.domain.service.RiskCutReport
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.system.exitProcess

private class XlsmReader(xlsmFile: File) {
    private val sharedStrings: List<String>
    private val sheetPaths: Map<String, String>
    private val zip: ZipFile = ZipFile(xlsmFile)

    init {
        sharedStrings = readSharedStrings()
        sheetPaths = readSheetPaths()
    }

    private fun newSafeDocBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }.newDocumentBuilder()

    private fun readSharedStrings(): List<String> {
        val entry = zip.getEntry("xl/sharedStrings.xml") ?: return emptyList()
        val doc = zip.getInputStream(entry).use { newSafeDocBuilder().parse(it) }
        val siNodes = doc.getElementsByTagName("si")
        val list = ArrayList<String>(siNodes.length)
        for (i in 0 until siNodes.length) {
            val si = siNodes.item(i) as Element
            val tNodes = si.getElementsByTagName("t")
            val sb = StringBuilder()
            for (j in 0 until tNodes.length) {
                sb.append(tNodes.item(j).textContent ?: "")
            }
            list.add(sb.toString())
        }
        return list
    }

    private fun readSheetPaths(): Map<String, String> {
        val wbEntry = zip.getEntry("xl/workbook.xml") ?: return emptyMap()
        val relsEntry = zip.getEntry("xl/_rels/workbook.xml.rels") ?: return emptyMap()

        val relsDoc = zip.getInputStream(relsEntry).use { newSafeDocBuilder().parse(it) }
        val relMap = HashMap<String, String>()
        val relNodes = relsDoc.getElementsByTagName("Relationship")
        for (i in 0 until relNodes.length) {
            val el = relNodes.item(i) as Element
            val id = el.getAttribute("Id")
            val target = el.getAttribute("Target").removePrefix("/").let {
                if (it.startsWith("xl/")) it else "xl/$it"
            }
            relMap[id] = target
        }

        val wbDoc = zip.getInputStream(wbEntry).use { newSafeDocBuilder().parse(it) }
        val map = LinkedHashMap<String, String>()
        val sheetNodes = wbDoc.getElementsByTagName("sheet")
        for (i in 0 until sheetNodes.length) {
            val el = sheetNodes.item(i) as Element
            val name = el.getAttribute("name")
            val rid = el.getAttribute("r:id")
            val path = relMap[rid]
            if (name.isNotBlank() && path != null) {
                map[name] = path
            }
        }
        return map
    }

    /**
     * Reads cells from sheet as Map<RowIndex(1-based), Map<ColIndex(1-based), CellValueString>>.
     */
    fun readSheetCells(sheetName: String): Map<Int, Map<Int, String>> {
        val path = sheetPaths[sheetName] ?: return emptyMap()
        val entry = zip.getEntry(path) ?: return emptyMap()
        val doc = zip.getInputStream(entry).use { newSafeDocBuilder().parse(it) }
        val rows = HashMap<Int, HashMap<Int, String>>()
        val rowNodes = doc.getElementsByTagName("row")
        for (i in 0 until rowNodes.length) {
            val rowEl = rowNodes.item(i) as Element
            val rowIdx = rowEl.getAttribute("r").toIntOrNull() ?: continue
            val rowMap = HashMap<Int, String>()
            val cNodes = rowEl.childNodes
            for (j in 0 until cNodes.length) {
                val n = cNodes.item(j)
                if (n.nodeType != Node.ELEMENT_NODE || n.nodeName != "c") continue
                val cEl = n as Element
                val ref = cEl.getAttribute("r")
                val colIdx = colLettersToIndex(ref)
                if (colIdx <= 0) continue
                val type = cEl.getAttribute("t")
                val value = when (type) {
                    "s" -> {
                        val vText = childText(cEl, "v")?.toIntOrNull()
                        if (vText != null && vText in sharedStrings.indices) sharedStrings[vText] else ""
                    }
                    "inlineStr" -> {
                        val isNode = firstChild(cEl, "is")
                        if (isNode != null) childText(isNode, "t") ?: "" else ""
                    }
                    else -> childText(cEl, "v") ?: ""
                }
                if (value.isNotEmpty()) {
                    rowMap[colIdx] = value
                }
            }
            if (rowMap.isNotEmpty()) rows[rowIdx] = rowMap
        }
        return rows
    }

    private fun firstChild(parent: Element, name: String): Element? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val n = children.item(i)
            if (n.nodeType == Node.ELEMENT_NODE && n.nodeName == name) return n as Element
        }
        return null
    }

    private fun childText(parent: Element, name: String): String? =
        firstChild(parent, name)?.textContent

    private fun colLettersToIndex(cellRef: String): Int {
        var col = 0
        for (ch in cellRef) {
            if (ch in 'A'..'Z') col = col * 26 + (ch - 'A' + 1)
            else if (ch in 'a'..'z') col = col * 26 + (ch - 'a' + 1)
            else break
        }
        return col
    }

    fun close() = zip.close()
}

private fun normalizeImportedNumber(raw: String?, digits: Int): String? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
    val asDigits = if (trimmed.all { it in '0'..'9' }) {
        trimmed
    } else {
        val bd = trimmed.toBigDecimalOrNull() ?: return null
        bd.setScale(0, RoundingMode.HALF_UP).toPlainString()
    }
    if (asDigits.isEmpty() || asDigits.length > digits || !asDigits.all { it in '0'..'9' }) return null
    return asDigits.padStart(digits, '0')
}

private fun readDecimal(raw: String?): BigDecimal {
    if (raw.isNullOrBlank()) return BigDecimal.ZERO
    return raw.trim().replace(",", "").toBigDecimalOrNull() ?: BigDecimal.ZERO
}

private data class SellLoadResult(val aggs: List<NumberAggregate>, val rowCount: Int, val sum: BigDecimal)

private fun loadSellColumn(cells: Map<Int, Map<Int, String>>, numCol: Int, amtCol: Int, digits: Int): SellLoadResult {
    val dict = LinkedHashMap<String, BigDecimal>()
    var rows = 0
    var sum = BigDecimal.ZERO
    val maxRow = cells.keys.maxOrNull() ?: 28
    for (r in 29..maxRow) {
        val row = cells[r] ?: continue
        val num = normalizeImportedNumber(row[numCol], digits) ?: continue
        val amt = readDecimal(row[amtCol])
        if (amt.compareTo(BigDecimal.ZERO) <= 0) continue
        dict[num] = (dict[num] ?: BigDecimal.ZERO).add(amt)
        sum = sum.add(amt)
        rows++
    }
    return SellLoadResult(dict.map { NumberAggregate(it.key, it.value) }, rows, sum)
}

private fun loadLimits(cells: Map<Int, Map<Int, String>>, numCol: Int, rateCol: Int, digits: Int): Map<String, BigDecimal> {
    val dict = LinkedHashMap<String, BigDecimal>()
    for (r in 4..103) {
        val row = cells[r] ?: continue
        val num = normalizeImportedNumber(row[numCol], digits) ?: continue
        dict[num] = readDecimal(row[rateCol])
    }
    return dict
}

private data class OracleResult(
    val cut1: BigDecimal, val cut2: BigDecimal, val cut3: BigDecimal,
    val keep1: BigDecimal, val keep2: BigDecimal, val keep3: BigDecimal,
    val send1: BigDecimal, val send2: BigDecimal, val send3: BigDecimal,
    val min1: BigDecimal, val max1: BigDecimal,
    val min2: BigDecimal, val max2: BigDecimal,
    val min3: BigDecimal, val max3: BigDecimal,
)

private fun excelFormulaOracle(
    spaceSize: Int, digits: Int, baseRate: BigDecimal, rank: Int,
    aggs: List<NumberAggregate>, limits: Map<String, BigDecimal>?,
    isThreeDown: Boolean, runComboSize: Int, toadAdj: BigDecimal = BigDecimal.ZERO,
): OracleResult {
    val sellMap = aggs.groupBy { it.numberText }.mapValues { (_, v) -> v.fold(BigDecimal.ZERO) { s, x -> s.add(x.totalSell) } }
    data class Row(val num: String, val sell: BigDecimal, val rate: BigDecimal, val prod: BigDecimal)
    val rows = ArrayList<Row>(spaceSize)
    for (i in 0 until spaceSize) {
        val num = i.toString().padStart(digits, '0')
        val sell = sellMap[num] ?: BigDecimal.ZERO
        val mult = limits?.get(num)
        val rate = if (mult != null) baseRate.multiply(mult) else baseRate
        rows.add(Row(num, sell, rate, sell.multiply(rate)))
    }
    rows.sortWith { a, b ->
        val c = b.prod.compareTo(a.prod)
        if (c != 0) c else a.num.compareTo(b.num)
    }

    val rankBd = BigDecimal.valueOf(rank.toLong())
    val pivot = rows[rank - 1].prod
    val cut1 = pivot
    var sum2 = BigDecimal.ZERO
    for (i in rank until spaceSize) sum2 = sum2.add(rows[i].prod)
    val cut2 = sum2.divide(rankBd, MathContext.DECIMAL128).add(pivot)

    val intBase = baseRate.setScale(0, RoundingMode.DOWN).toInt()
    val f3Start = if (runComboSize > 0) runComboSize * intBase else intBase
    var sum3 = BigDecimal.ZERO
    for (i in f3Start until spaceSize) sum3 = sum3.add(rows[i].prod)
    val cut3 = sum3.divide(rankBd, MathContext.DECIMAL128).add(pivot)

    fun eval(cut: BigDecimal): Triple<Array<BigDecimal>, BigDecimal, BigDecimal> {
        val cp = Array(rows.size) { BigDecimal.ZERO }
        var tk = BigDecimal.ZERO
        var ts = BigDecimal.ZERO
        for (i in rows.indices) {
            val c = if (cut.compareTo(rows[i].prod) < 0) cut else rows[i].prod
            var k = if (rows[i].rate.compareTo(BigDecimal.ZERO) > 0) c.divide(rows[i].rate, MathContext.DECIMAL128).setScale(0, RoundingMode.DOWN) else BigDecimal.ZERO
            if (k.compareTo(rows[i].sell) > 0) k = rows[i].sell
            cp[i] = c
            tk = tk.add(k)
            ts = ts.add(rows[i].sell.subtract(k))
        }
        return Triple(cp, tk, ts)
    }

    fun minMax(cp: Array<BigDecimal>, tk: BigDecimal): Pair<BigDecimal, BigDecimal> {
        val n = cp.size
        if (isThreeDown) {
            val s = cp.copyOf().apply { sortWith { a, b -> b.compareTo(a) } }
            return tk.subtract(s[0].add(s[1]).add(s[2]).add(s[3])) to
                tk.subtract(s[n - 1].add(s[n - 2]).add(s[n - 3]).add(s[n - 4]))
        }
        if (runComboSize == 2) {
            val vals = ArrayList<BigDecimal>(45)
            for (a in 0 until 10) for (b in (a + 1) until 10) vals.add(tk.subtract(cp[a]).subtract(cp[b]))
            return vals.minOf { it } to vals.maxOf { it }
        }
        if (runComboSize == 3) {
            val vals = ArrayList<BigDecimal>(120)
            for (a in 0 until 10) for (b in (a + 1) until 10) for (c in (b + 1) until 10) {
                vals.add(tk.subtract(cp[a]).subtract(cp[b]).subtract(cp[c]))
            }
            return vals.minOf { it } to vals.maxOf { it }
        }
        val vals = cp.map { tk.subtract(it).add(toadAdj) }
        return vals.minOf { it } to vals.maxOf { it }
    }

    val (cp1, tk1, ts1) = eval(cut1)
    val (cp2, tk2, ts2) = eval(cut2)
    val (cp3, tk3, ts3) = eval(cut3)
    val (min1, max1) = minMax(cp1, tk1)
    val (min2, max2) = minMax(cp2, tk2)
    val (min3, max3) = minMax(cp3, tk3)
    return OracleResult(cut1, cut2, cut3, tk1, tk2, tk3, ts1, ts2, ts3, min1, max1, min2, max2, min3, max3)
}

fun main(args: Array<String>) {
    val xlsmPath = args.firstOrNull() ?: "../lotto_v3.xlsm"
    val file = File(xlsmPath)
    if (!file.exists()) {
        System.err.println("FAIL: File not found: ${file.absolutePath}")
        exitProcess(1)
    }

    println("=== LottoAndroid (Kotlin BigDecimal) Full Parity Audit CLI ===")
    println("Source: ${file.absolutePath}")

    var passes = 0
    var failures = 0
    val defaultTol = BigDecimal("0.01")

    fun check(label: String, actual: BigDecimal, expected: BigDecimal, tol: BigDecimal = defaultTol) {
        val diff = actual.subtract(expected).abs()
        val ok = diff.compareTo(tol) <= 0
        if (ok) passes++ else failures++
        val status = if (ok) "PASS" else "FAIL"
        println("[%s] %-36s actual=%14s  expected=%14s  diff=%s".format(
            status, label,
            actual.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString(),
            expected.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString(),
            diff.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString(),
        ))
    }

    val reader = XlsmReader(file)
    try {
        val sellCells = reader.readSheetCells("SELL")
        val rateCells = reader.readSheetCells("RATELIMIT")
        val limits2 = loadLimits(rateCells, 5, 6, 2)
        val limits3 = loadLimits(rateCells, 8, 9, 3)
        println("Loaded RATELIMIT: 2D=${limits2.size}, 3D=${limits3.size}")

        val engine = RiskCutEngine()
        val prizeEngine = PrizeSettlementEngine()

        // 1. NUM2
        println("\n--- [1] NUM2 (Real SELL!B29:D + Excel Cached Oracle) ---")
        val twoUp = loadSellColumn(sellCells, 2, 3, 2)
        val rNum2 = engine.calculate(BetType.TwoUp, twoUp.aggs, BigDecimal("60"), limits2, 45, BigDecimal.ZERO)
        println("Loaded TWO_UP: ${twoUp.rowCount} rows, totalSell = ${twoUp.sum.toPlainString()}")

        check("NUM2 TotalSell", rNum2.totalSell, BigDecimal("8645"))
        check("NUM2 F1 CutLimit", rNum2.formula1.cutLimit, BigDecimal("4740"))
        check("NUM2 F2 CutLimit", rNum2.formula2.cutLimit, BigDecimal("8553.3333"))
        check("NUM2 F3 CutLimit", rNum2.formula3.cutLimit, BigDecimal("7142"))
        check("NUM2 F1 TotalKeep", rNum2.formula1.totalKeep, BigDecimal("7104"))
        check("NUM2 F2 TotalKeep", rNum2.formula2.totalKeep, BigDecimal("8609"))
        check("NUM2 F3 TotalKeep", rNum2.formula3.totalKeep, BigDecimal("8376"))
        check("NUM2 F1 TotalSend", rNum2.formula1.totalSend, BigDecimal("1541"))
        check("NUM2 F2 TotalSend", rNum2.formula2.totalSend, BigDecimal("36"))
        check("NUM2 F3 TotalSend", rNum2.formula3.totalSend, BigDecimal("269"))
        check("NUM2 F1 MinIncome", rNum2.formula1.minIncome, BigDecimal("2364"))
        check("NUM2 F2 MinIncome", rNum2.formula2.minIncome, BigDecimal("55.6667"))
        check("NUM2 F3 MinIncome", rNum2.formula3.minIncome, BigDecimal("1234"))
        check("NUM2 F1 MaxIncome", rNum2.formula1.maxIncome, BigDecimal("5904"))
        check("NUM2 F2 MaxIncome", rNum2.formula2.maxIncome, BigDecimal("7409"))
        check("NUM2 F3 MaxIncome", rNum2.formula3.maxIncome, BigDecimal("7176"))
        val row00 = rNum2.rows.first { it.numberText == "00" }
        check("NUM2 Sample 00 F1 Keep", row00.keepF1, BigDecimal("79"))
        check("NUM2 Sample 00 F1 Send", row00.sendF1, BigDecimal("71"))
        check("NUM2 Sample 00 F2 Keep", row00.keepF2, BigDecimal("142"))
        check("NUM2 Sample 00 F2 Send", row00.sendF2, BigDecimal("8"))
        check("NUM2 Sample 00 F3 Keep", row00.keepF3, BigDecimal("119"))
        check("NUM2 Sample 00 F3 Send", row00.sendF3, BigDecimal("31"))

        // 2. NUM2D
        println("\n--- [2] NUM2D (Real SELL!F29:H + Formula Oracle) ---")
        val twoDown = loadSellColumn(sellCells, 6, 7, 2)
        val rNum2D = engine.calculate(BetType.TwoDown, twoDown.aggs, BigDecimal("60"), limits2, 69, BigDecimal.ZERO)
        val oNum2D = excelFormulaOracle(100, 2, BigDecimal("60"), 69, twoDown.aggs, limits2, false, 0)
        println("Loaded TWO_DOWN: ${twoDown.rowCount} rows, totalSell = ${twoDown.sum.toPlainString()}")

        check("NUM2D TotalSell", rNum2D.totalSell, twoDown.sum)
        check("NUM2D F1 CutLimit", rNum2D.formula1.cutLimit, oNum2D.cut1)
        check("NUM2D F2 CutLimit", rNum2D.formula2.cutLimit, oNum2D.cut2)
        check("NUM2D F3 CutLimit", rNum2D.formula3.cutLimit, oNum2D.cut3)
        check("NUM2D F1 TotalKeep", rNum2D.formula1.totalKeep, oNum2D.keep1)
        check("NUM2D F2 TotalKeep", rNum2D.formula2.totalKeep, oNum2D.keep2)
        check("NUM2D F3 TotalKeep", rNum2D.formula3.totalKeep, oNum2D.keep3)
        check("NUM2D F1 TotalSend", rNum2D.formula1.totalSend, oNum2D.send1)
        check("NUM2D F2 TotalSend", rNum2D.formula2.totalSend, oNum2D.send2)
        check("NUM2D F3 TotalSend", rNum2D.formula3.totalSend, oNum2D.send3)
        check("NUM2D F1 MinIncome", rNum2D.formula1.minIncome, oNum2D.min1)
        check("NUM2D F1 MaxIncome", rNum2D.formula1.maxIncome, oNum2D.max1)
        check("NUM2D F2 MinIncome", rNum2D.formula2.minIncome, oNum2D.min2)
        check("NUM2D F2 MaxIncome", rNum2D.formula2.maxIncome, oNum2D.max2)
        check("NUM2D F3 MinIncome", rNum2D.formula3.minIncome, oNum2D.min3)
        check("NUM2D F3 MaxIncome", rNum2D.formula3.maxIncome, oNum2D.max3)

        // 3. NUM3
        println("\n--- [3] NUM3 (Golden Fixture + Real 3D Limits + ToadAdj=40) ---")
        val threeUpFixture = mutableListOf(
            NumberAggregate("000", BigDecimal("50")), NumberAggregate("111", BigDecimal("80")),
            NumberAggregate("123", BigDecimal("120")), NumberAggregate("338", BigDecimal("20")),
            NumberAggregate("383", BigDecimal("20")), NumberAggregate("833", BigDecimal("20")),
            NumberAggregate("459", BigDecimal("90")), NumberAggregate("743", BigDecimal("60")),
            NumberAggregate("912", BigDecimal("40")), NumberAggregate("999", BigDecimal("10")),
        )
        for (i in 200 until 950) {
            threeUpFixture.add(NumberAggregate(i.toString().padStart(3, '0'), BigDecimal.valueOf(((i % 7) + 1).toLong())))
        }
        val toadAdj = BigDecimal("40")
        val rNum3 = engine.calculate(BetType.ThreeUp, threeUpFixture, BigDecimal("500"), limits3, 699, toadAdj)
        val oNum3 = excelFormulaOracle(1000, 3, BigDecimal("500"), 699, threeUpFixture, limits3, false, 0, toadAdj)
        check("NUM3 F1 CutLimit", rNum3.formula1.cutLimit, oNum3.cut1)
        check("NUM3 F2 CutLimit", rNum3.formula2.cutLimit, oNum3.cut2)
        check("NUM3 F3 CutLimit", rNum3.formula3.cutLimit, oNum3.cut3)
        check("NUM3 F1 TotalKeep", rNum3.formula1.totalKeep, oNum3.keep1)
        check("NUM3 F2 TotalKeep", rNum3.formula2.totalKeep, oNum3.keep2)
        check("NUM3 F3 TotalKeep", rNum3.formula3.totalKeep, oNum3.keep3)
        check("NUM3 F1 MinIncomeWithAdj", rNum3.formula1.minIncomeWithAdj, oNum3.min1)
        check("NUM3 F1 MaxIncomeWithAdj", rNum3.formula1.maxIncomeWithAdj, oNum3.max1)
        check("NUM3 F2 MinIncomeWithAdj", rNum3.formula2.minIncomeWithAdj, oNum3.min2)
        check("NUM3 F2 MaxIncomeWithAdj", rNum3.formula2.maxIncomeWithAdj, oNum3.max2)
        check("NUM3 F3 MinIncomeWithAdj", rNum3.formula3.minIncomeWithAdj, oNum3.min3)
        check("NUM3 F3 MaxIncomeWithAdj", rNum3.formula3.maxIncomeWithAdj, oNum3.max3)

        // 4. NUM3D
        println("\n--- [4] NUM3D (Golden Fixture + 4-Draw Min/Max Overlap Exclusion) ---")
        val threeDownFixture = (0 until 850).map { i ->
            NumberAggregate(i.toString().padStart(3, '0'), BigDecimal.valueOf(((i % 13) * 5 + 10).toLong()))
        }
        val rNum3D = engine.calculate(BetType.ThreeDown, threeDownFixture, BigDecimal("120"), limits3, 780, BigDecimal.ZERO)
        val oNum3D = excelFormulaOracle(1000, 3, BigDecimal("120"), 780, threeDownFixture, limits3, true, 0)
        check("NUM3D F1 CutLimit", rNum3D.formula1.cutLimit, oNum3D.cut1)
        check("NUM3D F2 CutLimit", rNum3D.formula2.cutLimit, oNum3D.cut2)
        check("NUM3D F3 CutLimit", rNum3D.formula3.cutLimit, oNum3D.cut3)
        check("NUM3D F1 TotalKeep", rNum3D.formula1.totalKeep, oNum3D.keep1)
        check("NUM3D F2 TotalKeep", rNum3D.formula2.totalKeep, oNum3D.keep2)
        check("NUM3D F3 TotalKeep", rNum3D.formula3.totalKeep, oNum3D.keep3)
        check("NUM3D F1 MinProf(4-draw)", rNum3D.formula1.minIncome, oNum3D.min1)
        check("NUM3D F1 MaxProf(4-draw)", rNum3D.formula1.maxIncome, oNum3D.max1)
        check("NUM3D F2 MinProf(4-draw)", rNum3D.formula2.minIncome, oNum3D.min2)
        check("NUM3D F2 MaxProf(4-draw)", rNum3D.formula2.maxIncome, oNum3D.max2)
        check("NUM3D F3 MinProf(4-draw)", rNum3D.formula3.minIncome, oNum3D.min3)
        check("NUM3D F3 MaxProf(4-draw)", rNum3D.formula3.maxIncome, oNum3D.max3)

        // 5. NUM1-2
        println("\n--- [5] NUM1-2 (Golden Fixture + 45 Pairs C(10,2)) ---")
        val run2Fixture = (0 until 10).map { i -> NumberAggregate(i.toString(), BigDecimal.valueOf(((i + 1) * 50).toLong())) }
        val rNum12 = engine.calculate(BetType.RunTwo, run2Fixture, BigDecimal("3"), null, 9, BigDecimal.ZERO)
        val oNum12 = excelFormulaOracle(10, 1, BigDecimal("3"), 9, run2Fixture, null, false, 2)
        check("NUM1-2 Combo Count", BigDecimal.valueOf(rNum12.combinations.size.toLong()), BigDecimal("45"), BigDecimal.ZERO)
        check("NUM1-2 F1 CutLimit", rNum12.formula1.cutLimit, oNum12.cut1)
        check("NUM1-2 F2 CutLimit", rNum12.formula2.cutLimit, oNum12.cut2)
        check("NUM1-2 F3 CutLimit", rNum12.formula3.cutLimit, oNum12.cut3)
        check("NUM1-2 F1 TotalKeep", rNum12.formula1.totalKeep, oNum12.keep1)
        check("NUM1-2 F2 TotalKeep", rNum12.formula2.totalKeep, oNum12.keep2)
        check("NUM1-2 F3 TotalKeep", rNum12.formula3.totalKeep, oNum12.keep3)
        check("NUM1-2 F1 MinIncome(pair)", rNum12.formula1.minIncome, oNum12.min1)
        check("NUM1-2 F1 MaxIncome(pair)", rNum12.formula1.maxIncome, oNum12.max1)
        check("NUM1-2 F3 MinIncome(pair)", rNum12.formula3.minIncome, oNum12.min3)
        check("NUM1-2 F3 MaxIncome(pair)", rNum12.formula3.maxIncome, oNum12.max3)

        // 6. NUM1-3
        println("\n--- [6] NUM1-3 (Golden Fixture + 120 Triples C(10,3)) ---")
        val run3Fixture = (0 until 10).map { i -> NumberAggregate(i.toString(), BigDecimal.valueOf(((i + 1) * 40).toLong())) }
        val rNum13 = engine.calculate(BetType.RunThree, run3Fixture, BigDecimal("2"), null, 8, BigDecimal.ZERO)
        val oNum13 = excelFormulaOracle(10, 1, BigDecimal("2"), 8, run3Fixture, null, false, 3)
        check("NUM1-3 Combo Count", BigDecimal.valueOf(rNum13.combinations.size.toLong()), BigDecimal("120"), BigDecimal.ZERO)
        check("NUM1-3 F1 CutLimit", rNum13.formula1.cutLimit, oNum13.cut1)
        check("NUM1-3 F2 CutLimit", rNum13.formula2.cutLimit, oNum13.cut2)
        check("NUM1-3 F3 CutLimit", rNum13.formula3.cutLimit, oNum13.cut3)
        check("NUM1-3 F1 TotalKeep", rNum13.formula1.totalKeep, oNum13.keep1)
        check("NUM1-3 F2 TotalKeep", rNum13.formula2.totalKeep, oNum13.keep2)
        check("NUM1-3 F3 TotalKeep", rNum13.formula3.totalKeep, oNum13.keep3)
        check("NUM1-3 F1 MinIncome(triple)", rNum13.formula1.minIncome, oNum13.min1)
        check("NUM1-3 F1 MaxIncome(triple)", rNum13.formula1.maxIncome, oNum13.max1)
        check("NUM1-3 F3 MinIncome(triple)", rNum13.formula3.minIncome, oNum13.min3)
        check("NUM1-3 F3 MaxIncome(triple)", rNum13.formula3.maxIncome, oNum13.max3)

        // 7. PRIZE
        println("\n--- [7] PRIZE (Cached Excel 00 + Multi-Type 12-Slot + MaxCase) ---")
        val num2OnlyReports = BetType.cutEligibleTypes.associateWith { bt ->
            if (bt == BetType.TwoUp) rNum2
            else engine.calculate(bt, emptyList(), BigDecimal.valueOf((PayoutCalculator.defaultBaseRates[bt] ?: 0).toLong()), null, bt.defaultRank)
        }
        val prize00 = prizeEngine.calculate(DrawResults(twoUp = "00"), num2OnlyReports, BigDecimal.ZERO)
        check("PRIZE(00) AllIn Profit", prize00.overallAllIn.profit, BigDecimal("-355"))
        check("PRIZE(00) F1 Profit", prize00.overallFormula1.profit, BigDecimal("2364"))
        check("PRIZE(00) F2 Profit", prize00.overallFormula2.profit, BigDecimal("55.6667"))
        check("PRIZE(00) F3 Profit", prize00.overallFormula3.profit, BigDecimal("1234"))

        val allReports: Map<BetType, RiskCutReport> = mapOf(
            BetType.TwoUp to rNum2,
            BetType.TwoDown to rNum2D,
            BetType.ThreeUp to rNum3,
            BetType.ThreeDown to rNum3D,
            BetType.RunTwo to rNum12,
            BetType.RunThree to rNum13,
        )
        val maxCase = prizeEngine.findMaxCase(allReports)
        val prizeMax = prizeEngine.calculate(maxCase, allReports, toadAdj)
        val sumSellAll = allReports.values.fold(BigDecimal.ZERO) { s, r -> s.add(r.totalSell) }
        val sumF1Keep = allReports.values.fold(BigDecimal.ZERO) { s, r -> s.add(r.formula1.totalKeep) }
        val sumF1Send = allReports.values.fold(BigDecimal.ZERO) { s, r -> s.add(r.formula1.totalSend) }
        check("PRIZE(MaxCase) TotalSell", prizeMax.overallAllIn.totalSell, sumSellAll)
        check("PRIZE(MaxCase) F1 TotalKeep", prizeMax.overallFormula1.totalKeep, sumF1Keep)
        check("PRIZE(MaxCase) F1 TotalSend", prizeMax.overallFormula1.totalSend, sumF1Send)
        check("PRIZE(MaxCase) F1 NetWithToad", prizeMax.overallFormula1.netProfitWithToadAdj, prizeMax.overallFormula1.profit.add(toadAdj))
        check("PRIZE(MaxCase) F1 NetSendEq", prizeMax.overallFormula1.netSend, sumF1Send.subtract(prizeMax.overallFormula1.winSend))

        // 8. Expansion & Bug Fixes
        println("\n--- [8] Expansion & Legacy Bug Fixes ---")
        val exp = NumberExpansionService()
        val perm111 = exp.expandThreeDigitPerm("111", BigDecimal("10"), BigDecimal.ZERO)
        check("BugFix 111 perm count", BigDecimal.valueOf(perm111.size.toLong()), BigDecimal.ONE, BigDecimal.ZERO)
        val door5 = exp.expandDoor19("5", BigDecimal("10"), BigDecimal.ZERO)
        check("Door19(5) count", BigDecimal.valueOf(door5.size.toLong()), BigDecimal("19"), BigDecimal.ZERO)
        val toad338 = exp.expandThreeDigitWithToad("338", BigDecimal.ZERO, BigDecimal("100"), BigDecimal.ZERO, BigDecimal("500"), BigDecimal("100"))
        val adj338 = toad338.filter { it.betType == BetType.ThreeToadAdj }.fold(BigDecimal.ZERO) { s, x -> s.add(x.amount) }
        check("Toad(338,100) adj", adj338, BigDecimal("40"), BigDecimal.ZERO)
        val toad123 = exp.expandThreeDigitWithToad("123", BigDecimal.ZERO, BigDecimal("60"), BigDecimal.ZERO, BigDecimal("500"), BigDecimal("100"))
        val perm123Count = toad123.count { it.betType == BetType.ThreeUp }
        check("Toad(123,60) unique perms", BigDecimal.valueOf(perm123Count.toLong()), BigDecimal("6"), BigDecimal.ZERO)
        val adj123 = toad123.filter { it.betType == BetType.ThreeToadAdj }.fold(BigDecimal.ZERO) { s, x -> s.add(x.amount) }
        check("Toad(123,60) adj", adj123, BigDecimal("-12"), BigDecimal.ZERO)
    } finally {
        reader.close()
    }

    println("\n--- Result: $passes PASS, $failures FAIL (${if (failures == 0) "ALL PARITY CHECKS PASSED" else "HAS FAILURES"}) ---")
    exitProcess(if (failures == 0) 0 else 2)
}
