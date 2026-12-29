package com.lotto.domain.service

import com.lotto.domain.enums.BetType
import com.lotto.domain.enums.RiskFormula
import com.lotto.domain.model.NumberAggregate
import com.lotto.domain.value.LotteryNumber
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

data class FormulaResult(
    val formula: RiskFormula,
    val cutLimit: BigDecimal,
    val totalKeep: BigDecimal,
    val totalSend: BigDecimal,
    val minIncome: BigDecimal,
    val maxIncome: BigDecimal,
    val minIncomeWithAdj: BigDecimal,
    val maxIncomeWithAdj: BigDecimal,
)

data class RiskCutRow(
    val rank: Int,
    val numberText: String,
    val sell: BigDecimal,
    val effectiveRate: BigDecimal,
    val product: BigDecimal,
    val cutPayoutF1: BigDecimal,
    val remainPayoutF1: BigDecimal,
    val keepF1: BigDecimal,
    val sendF1: BigDecimal,
    val incomeF1: BigDecimal,
    val maxIncomeF1: BigDecimal,
    val cutPayoutF2: BigDecimal,
    val remainPayoutF2: BigDecimal,
    val keepF2: BigDecimal,
    val sendF2: BigDecimal,
    val incomeF2: BigDecimal,
    val maxIncomeF2: BigDecimal,
    val cutPayoutF3: BigDecimal,
    val remainPayoutF3: BigDecimal,
    val keepF3: BigDecimal,
    val sendF3: BigDecimal,
    val incomeF3: BigDecimal,
    val maxIncomeF3: BigDecimal,
)

data class RunComboRow(
    val combination: String,
    val incomeF1: BigDecimal,
    val incomeF2: BigDecimal,
    val incomeF3: BigDecimal,
)

data class RiskCutReport(
    val betType: BetType,
    val rank: Int,
    val baseRate: BigDecimal,
    val toadAdjustment: BigDecimal,
    val totalSell: BigDecimal,
    val formula1: FormulaResult,
    val formula2: FormulaResult,
    val formula3: FormulaResult,
    val rows: List<RiskCutRow>,
    val combinations: List<RunComboRow>,
)

/**
 * Pure risk-hedging engine with Exact Excel Parity Mode:
 * keep = ROUNDDOWN(cutPayout / effRate, 0), income = totalKeep - cutPayout.
 * Supports all 6 cut sheets: NUM2, NUM2D, NUM3, NUM3D (4-draw min/max), NUM1-2 (45 pairs), NUM1-3 (120 triples).
 */
class RiskCutEngine {
    private data class BaseEntry(
        val number: String,
        val sell: BigDecimal,
        val effRate: BigDecimal,
        val product: BigDecimal,
    )

    private data class FormulaArrays(
        val cutPayout: Array<BigDecimal>,
        val remainPayout: Array<BigDecimal>,
        val keep: Array<BigDecimal>,
        val send: Array<BigDecimal>,
        val totalKeep: BigDecimal,
        val totalSend: BigDecimal,
    )

    fun calculate(
        betType: BetType,
        aggregates: List<NumberAggregate>,
        baseRate: BigDecimal,
        limitsForDigitLength: Map<String, BigDecimal>?,
        rank: Int,
        toadAdjustment: BigDecimal = BigDecimal.ZERO,
    ): RiskCutReport {
        require(betType != BetType.ThreeToad && betType != BetType.ThreeToadAdj) {
            "Risk cut is not defined for $betType."
        }

        val n = betType.numberSpaceSize
        val digitLength = betType.digitLength
        require(rank in 1..n) { "Rank must be between 1 and $n for $betType." }

        val sellMap = HashMap<String, BigDecimal>(aggregates.size.coerceAtLeast(16))
        for (agg in aggregates) {
            val normalized = LotteryNumber.normalize(agg.numberText, digitLength)
            val existing = sellMap[normalized]
            sellMap[normalized] = if (existing != null) existing.add(agg.totalSell) else agg.totalSell
        }

        val baseRows = ArrayList<BaseEntry>(n)
        var totalSell = BigDecimal.ZERO
        for (i in 0 until n) {
            val numText = LotteryNumber.fromInt(i, digitLength).value
            val sell = sellMap[numText] ?: BigDecimal.ZERO
            val effRate = PayoutCalculator.getEffectiveRate(betType, numText, baseRate, limitsForDigitLength)
            val product = sell.multiply(effRate)
            totalSell = totalSell.add(sell)
            baseRows.add(BaseEntry(numText, sell, effRate, product))
        }

        // Sort product DESC, tie-break number ASC for deterministic parity
        baseRows.sortWith { a, b ->
            val cmp = b.product.compareTo(a.product)
            if (cmp != 0) cmp else a.number.compareTo(b.number)
        }

        val rankBd = BigDecimal.valueOf(rank.toLong())
        val pivot = baseRows[rank - 1].product

        // Formula 1: cut1 = P[r]
        val cut1 = pivot

        // Formula 2: cut2 = SUM(P[r+1..N]) / r + P[r]
        var tailSum2 = BigDecimal.ZERO
        for (i in rank until n) {
            tailSum2 = tailSum2.add(baseRows[i].product)
        }
        val cut2 = tailSum2.divide(rankBd, MathContext.DECIMAL128).add(pivot)

        // Formula 3: start index depends on betType (1-based: B+1, 2B+1 for NUM1-2, 3B+1 for NUM1-3)
        val intBase = baseRate.setScale(0, RoundingMode.DOWN).toInt()
        val f3Start0Based = when (betType) {
            BetType.RunTwo -> 2 * intBase
            BetType.RunThree -> 3 * intBase
            else -> intBase
        }
        var tailSum3 = BigDecimal.ZERO
        if (f3Start0Based in 0 until n) {
            for (i in f3Start0Based until n) {
                tailSum3 = tailSum3.add(baseRows[i].product)
            }
        }
        val cut3 = tailSum3.divide(rankBd, MathContext.DECIMAL128).add(pivot)

        val c1 = computeFormulaArrays(baseRows, cut1)
        val c2 = computeFormulaArrays(baseRows, cut2)
        val c3 = computeFormulaArrays(baseRows, cut3)

        val adjForType = if (betType == BetType.ThreeUp) toadAdjustment else BigDecimal.ZERO

        val rows = ArrayList<RiskCutRow>(n)
        val combos = ArrayList<RunComboRow>()

        val min1: BigDecimal
        val max1: BigDecimal
        val min2: BigDecimal
        val max2: BigDecimal
        val min3: BigDecimal
        val max3: BigDecimal

        when (betType) {
            BetType.ThreeDown -> {
                val (minProf1, maxProf1) = computeThreeDownMinMax(c1.cutPayout, c1.totalKeep)
                val (minProf2, maxProf2) = computeThreeDownMinMax(c2.cutPayout, c2.totalKeep)
                val (minProf3, maxProf3) = computeThreeDownMinMax(c3.cutPayout, c3.totalKeep)

                for (i in 0 until n) {
                    val b = baseRows[i]
                    rows.add(
                        RiskCutRow(
                            rank = i + 1,
                            numberText = b.number,
                            sell = b.sell,
                            effectiveRate = b.effRate,
                            product = b.product,
                            cutPayoutF1 = c1.cutPayout[i],
                            remainPayoutF1 = c1.remainPayout[i],
                            keepF1 = c1.keep[i],
                            sendF1 = c1.send[i],
                            incomeF1 = minProf1[i],
                            maxIncomeF1 = maxProf1[i],
                            cutPayoutF2 = c2.cutPayout[i],
                            remainPayoutF2 = c2.remainPayout[i],
                            keepF2 = c2.keep[i],
                            sendF2 = c2.send[i],
                            incomeF2 = minProf2[i],
                            maxIncomeF2 = maxProf2[i],
                            cutPayoutF3 = c3.cutPayout[i],
                            remainPayoutF3 = c3.remainPayout[i],
                            keepF3 = c3.keep[i],
                            sendF3 = c3.send[i],
                            incomeF3 = minProf3[i],
                            maxIncomeF3 = maxProf3[i],
                        ),
                    )
                }

                min1 = minProf1.minOf { it }
                max1 = maxProf1.maxOf { it }
                min2 = minProf2.minOf { it }
                max2 = maxProf2.maxOf { it }
                min3 = minProf3.minOf { it }
                max3 = maxProf3.maxOf { it }
            }

            BetType.RunTwo -> {
                for (i in 0 until n) {
                    val b = baseRows[i]
                    val i1 = c1.totalKeep.subtract(c1.cutPayout[i])
                    val i2 = c2.totalKeep.subtract(c2.cutPayout[i])
                    val i3 = c3.totalKeep.subtract(c3.cutPayout[i])
                    rows.add(buildSingleRow(i + 1, b, c1, c2, c3, i, i1, i2, i3))
                }
                for (a in 0 until 10) {
                    for (b in (a + 1) until 10) {
                        val key = "${baseRows[a].number},${baseRows[b].number}"
                        val i1 = c1.totalKeep.subtract(c1.cutPayout[a]).subtract(c1.cutPayout[b])
                        val i2 = c2.totalKeep.subtract(c2.cutPayout[a]).subtract(c2.cutPayout[b])
                        val i3 = c3.totalKeep.subtract(c3.cutPayout[a]).subtract(c3.cutPayout[b])
                        combos.add(RunComboRow(key, i1, i2, i3))
                    }
                }
                min1 = combos.minOf { it.incomeF1 }
                max1 = combos.maxOf { it.incomeF1 }
                min2 = combos.minOf { it.incomeF2 }
                max2 = combos.maxOf { it.incomeF2 }
                min3 = combos.minOf { it.incomeF3 }
                max3 = combos.maxOf { it.incomeF3 }
            }

            BetType.RunThree -> {
                for (i in 0 until n) {
                    val b = baseRows[i]
                    val i1 = c1.totalKeep.subtract(c1.cutPayout[i])
                    val i2 = c2.totalKeep.subtract(c2.cutPayout[i])
                    val i3 = c3.totalKeep.subtract(c3.cutPayout[i])
                    rows.add(buildSingleRow(i + 1, b, c1, c2, c3, i, i1, i2, i3))
                }
                for (a in 0 until 10) {
                    for (b in (a + 1) until 10) {
                        for (c in (b + 1) until 10) {
                            val key = "${baseRows[a].number},${baseRows[b].number},${baseRows[c].number}"
                            val i1 = c1.totalKeep.subtract(c1.cutPayout[a]).subtract(c1.cutPayout[b]).subtract(c1.cutPayout[c])
                            val i2 = c2.totalKeep.subtract(c2.cutPayout[a]).subtract(c2.cutPayout[b]).subtract(c2.cutPayout[c])
                            val i3 = c3.totalKeep.subtract(c3.cutPayout[a]).subtract(c3.cutPayout[b]).subtract(c3.cutPayout[c])
                            combos.add(RunComboRow(key, i1, i2, i3))
                        }
                    }
                }
                min1 = combos.minOf { it.incomeF1 }
                max1 = combos.maxOf { it.incomeF1 }
                min2 = combos.minOf { it.incomeF2 }
                max2 = combos.maxOf { it.incomeF2 }
                min3 = combos.minOf { it.incomeF3 }
                max3 = combos.maxOf { it.incomeF3 }
            }

            else -> {
                // NUM2, NUM2D, NUM3
                for (i in 0 until n) {
                    val b = baseRows[i]
                    val i1 = c1.totalKeep.subtract(c1.cutPayout[i]).add(adjForType)
                    val i2 = c2.totalKeep.subtract(c2.cutPayout[i]).add(adjForType)
                    val i3 = c3.totalKeep.subtract(c3.cutPayout[i]).add(adjForType)
                    rows.add(buildSingleRow(i + 1, b, c1, c2, c3, i, i1, i2, i3))
                }
                min1 = rows.minOf { it.incomeF1 }
                max1 = rows.maxOf { it.incomeF1 }
                min2 = rows.minOf { it.incomeF2 }
                max2 = rows.maxOf { it.incomeF2 }
                min3 = rows.minOf { it.incomeF3 }
                max3 = rows.maxOf { it.incomeF3 }
            }
        }

        return RiskCutReport(
            betType = betType,
            rank = rank,
            baseRate = baseRate,
            toadAdjustment = adjForType,
            totalSell = totalSell,
            formula1 = FormulaResult(RiskFormula.Formula1, cut1, c1.totalKeep, c1.totalSend, min1.subtract(adjForType), max1.subtract(adjForType), min1, max1),
            formula2 = FormulaResult(RiskFormula.Formula2, cut2, c2.totalKeep, c2.totalSend, min2.subtract(adjForType), max2.subtract(adjForType), min2, max2),
            formula3 = FormulaResult(RiskFormula.Formula3, cut3, c3.totalKeep, c3.totalSend, min3.subtract(adjForType), max3.subtract(adjForType), min3, max3),
            rows = rows,
            combinations = combos,
        )
    }

    private fun buildSingleRow(
        rank: Int,
        b: BaseEntry,
        c1: FormulaArrays,
        c2: FormulaArrays,
        c3: FormulaArrays,
        i: Int,
        i1: BigDecimal,
        i2: BigDecimal,
        i3: BigDecimal,
    ): RiskCutRow = RiskCutRow(
        rank = rank,
        numberText = b.number,
        sell = b.sell,
        effectiveRate = b.effRate,
        product = b.product,
        cutPayoutF1 = c1.cutPayout[i],
        remainPayoutF1 = c1.remainPayout[i],
        keepF1 = c1.keep[i],
        sendF1 = c1.send[i],
        incomeF1 = i1,
        maxIncomeF1 = i1,
        cutPayoutF2 = c2.cutPayout[i],
        remainPayoutF2 = c2.remainPayout[i],
        keepF2 = c2.keep[i],
        sendF2 = c2.send[i],
        incomeF2 = i2,
        maxIncomeF2 = i2,
        cutPayoutF3 = c3.cutPayout[i],
        remainPayoutF3 = c3.remainPayout[i],
        keepF3 = c3.keep[i],
        sendF3 = c3.send[i],
        incomeF3 = i3,
        maxIncomeF3 = i3,
    )

    private fun computeFormulaArrays(baseRows: List<BaseEntry>, cutLimit: BigDecimal): FormulaArrays {
        val n = baseRows.size
        val cutPayout = Array(n) { BigDecimal.ZERO }
        val remainPayout = Array(n) { BigDecimal.ZERO }
        val keep = Array(n) { BigDecimal.ZERO }
        val send = Array(n) { BigDecimal.ZERO }
        var totalKeep = BigDecimal.ZERO
        var totalSend = BigDecimal.ZERO

        for (i in 0 until n) {
            val b = baseRows[i]
            var cp = if (cutLimit.compareTo(b.product) < 0) cutLimit else b.product
            if (cp.compareTo(BigDecimal.ZERO) < 0) cp = BigDecimal.ZERO

            val rp = b.product.subtract(cp)
            // Exact Excel Parity Mode: ROUNDDOWN(cutPayout / effRate, 0)
            var k = if (b.effRate.compareTo(BigDecimal.ZERO) > 0) {
                cp.divide(b.effRate, MathContext.DECIMAL128).setScale(0, RoundingMode.DOWN)
            } else {
                BigDecimal.ZERO
            }
            if (k.compareTo(b.sell) > 0) k = b.sell
            val s = b.sell.subtract(k)

            cutPayout[i] = cp
            remainPayout[i] = rp
            keep[i] = k
            send[i] = s
            totalKeep = totalKeep.add(k)
            totalSend = totalSend.add(s)
        }

        return FormulaArrays(cutPayout, remainPayout, keep, send, totalKeep, totalSend)
    }

    private fun computeThreeDownMinMax(
        cutPayout: Array<BigDecimal>,
        totalKeep: BigDecimal,
    ): Pair<Array<BigDecimal>, Array<BigDecimal>> {
        val n = cutPayout.size
        val minProf = Array(n) { BigDecimal.ZERO }
        val maxProf = Array(n) { BigDecimal.ZERO }

        val sortedDesc = cutPayout.copyOf()
        sortedDesc.sortWith { a, b -> b.compareTo(a) }

        val top4 = sortedDesc[0].add(sortedDesc[1]).add(sortedDesc[2]).add(sortedDesc[3])
        val top3 = sortedDesc[0].add(sortedDesc[1]).add(sortedDesc[2])
        val bot4 = sortedDesc[n - 1].add(sortedDesc[n - 2]).add(sortedDesc[n - 3]).add(sortedDesc[n - 4])
        val bot3 = sortedDesc[n - 1].add(sortedDesc[n - 2]).add(sortedDesc[n - 3])

        val fourthHighest = sortedDesc[3]
        val fourthLowest = sortedDesc[n - 4]
        var highCount = 0
        var lowCount = 0

        for (i in 0 until n) {
            if (cutPayout[i].compareTo(fourthHighest) >= 0 && highCount < 4) {
                minProf[i] = totalKeep.subtract(top4)
                highCount++
            } else {
                minProf[i] = totalKeep.subtract(top3).subtract(cutPayout[i])
            }
        }

        for (i in (n - 1) downTo 0) {
            if (cutPayout[i].compareTo(fourthLowest) <= 0 && lowCount < 4) {
                maxProf[i] = totalKeep.subtract(bot4)
                lowCount++
            } else {
                maxProf[i] = totalKeep.subtract(bot3).subtract(cutPayout[i])
            }
        }

        return minProf to maxProf
    }
}
