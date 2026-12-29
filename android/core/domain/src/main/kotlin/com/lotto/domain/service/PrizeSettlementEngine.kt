package com.lotto.domain.service

import com.lotto.domain.enums.BetType
import com.lotto.domain.model.DrawResults
import com.lotto.domain.value.LotteryNumber
import java.math.BigDecimal

data class PrizeModeSummary(
    val modeName: String,
    val totalSell: BigDecimal,
    val winKeep: BigDecimal,
    val winSend: BigDecimal,
    val winTotal: BigDecimal,
    val totalSend: BigDecimal,
    val netSend: BigDecimal,
    val totalKeep: BigDecimal,
    val profit: BigDecimal,
    val netProfitWithToadAdj: BigDecimal,
)

data class PrizeTypeBreakdown(
    val betType: BetType,
    val winningNumbers: List<String>,
    val allIn: PrizeModeSummary,
    val formula1: PrizeModeSummary,
    val formula2: PrizeModeSummary,
    val formula3: PrizeModeSummary,
)

data class PrizeSettlementResult(
    val results: DrawResults,
    val toadAdjustment: BigDecimal,
    val overallAllIn: PrizeModeSummary,
    val overallFormula1: PrizeModeSummary,
    val overallFormula2: PrizeModeSummary,
    val overallFormula3: PrizeModeSummary,
    val breakdowns: List<PrizeTypeBreakdown>,
)

/**
 * Evaluates the 12 winning slots across All-In and Formulas 1–3, plus MaxCase stress testing.
 */
class PrizeSettlementEngine {
    fun calculate(
        results: DrawResults,
        reports: Map<BetType, RiskCutReport>,
        toadAdjustment: BigDecimal,
    ): PrizeSettlementResult {
        val breakdowns = ArrayList<PrizeTypeBreakdown>(6)

        var allSell = BigDecimal.ZERO
        var allWin = BigDecimal.ZERO
        var allProfit = BigDecimal.ZERO
        var f1WinKeep = BigDecimal.ZERO
        var f1WinSend = BigDecimal.ZERO
        var f1Send = BigDecimal.ZERO
        var f1Keep = BigDecimal.ZERO
        var f1Profit = BigDecimal.ZERO
        var f2WinKeep = BigDecimal.ZERO
        var f2WinSend = BigDecimal.ZERO
        var f2Send = BigDecimal.ZERO
        var f2Keep = BigDecimal.ZERO
        var f2Profit = BigDecimal.ZERO
        var f3WinKeep = BigDecimal.ZERO
        var f3WinSend = BigDecimal.ZERO
        var f3Send = BigDecimal.ZERO
        var f3Keep = BigDecimal.ZERO
        var f3Profit = BigDecimal.ZERO

        for (betType in BetType.cutEligibleTypes) {
            val report = requireNotNull(reports[betType]) { "Missing report for $betType" }
            val winning = getWinningNumbers(results, betType)
            val lookup = report.rows.associateBy { it.numberText }

            var typeWinAll = BigDecimal.ZERO
            var typeWinKeep1 = BigDecimal.ZERO
            var typeWinSend1 = BigDecimal.ZERO
            var typeWinKeep2 = BigDecimal.ZERO
            var typeWinSend2 = BigDecimal.ZERO
            var typeWinKeep3 = BigDecimal.ZERO
            var typeWinSend3 = BigDecimal.ZERO

            for (num in winning) {
                val row = lookup[num] ?: continue
                typeWinAll = typeWinAll.add(row.product)
                typeWinKeep1 = typeWinKeep1.add(row.cutPayoutF1)
                typeWinSend1 = typeWinSend1.add(row.remainPayoutF1)
                typeWinKeep2 = typeWinKeep2.add(row.cutPayoutF2)
                typeWinSend2 = typeWinSend2.add(row.remainPayoutF2)
                typeWinKeep3 = typeWinKeep3.add(row.cutPayoutF3)
                typeWinSend3 = typeWinSend3.add(row.remainPayoutF3)
            }

            val adj = if (betType == BetType.ThreeUp) toadAdjustment else BigDecimal.ZERO
            val pAll = report.totalSell.subtract(typeWinAll)
            val p1 = report.formula1.totalKeep.subtract(typeWinKeep1)
            val p2 = report.formula2.totalKeep.subtract(typeWinKeep2)
            val p3 = report.formula3.totalKeep.subtract(typeWinKeep3)

            val sAll = PrizeModeSummary("รับเองหมด", report.totalSell, typeWinAll, BigDecimal.ZERO, typeWinAll, BigDecimal.ZERO, BigDecimal.ZERO, report.totalSell, pAll, pAll.add(adj))
            val sF1 = PrizeModeSummary("สูตร 1", report.totalSell, typeWinKeep1, typeWinSend1, typeWinAll, report.formula1.totalSend, report.formula1.totalSend.subtract(typeWinSend1), report.formula1.totalKeep, p1, p1.add(adj))
            val sF2 = PrizeModeSummary("สูตร 2", report.totalSell, typeWinKeep2, typeWinSend2, typeWinAll, report.formula2.totalSend, report.formula2.totalSend.subtract(typeWinSend2), report.formula2.totalKeep, p2, p2.add(adj))
            val sF3 = PrizeModeSummary("สูตร 3", report.totalSell, typeWinKeep3, typeWinSend3, typeWinAll, report.formula3.totalSend, report.formula3.totalSend.subtract(typeWinSend3), report.formula3.totalKeep, p3, p3.add(adj))

            breakdowns.add(PrizeTypeBreakdown(betType, winning, sAll, sF1, sF2, sF3))

            allSell = allSell.add(report.totalSell)
            allWin = allWin.add(typeWinAll)
            allProfit = allProfit.add(sAll.profit)

            f1WinKeep = f1WinKeep.add(typeWinKeep1)
            f1WinSend = f1WinSend.add(typeWinSend1)
            f1Send = f1Send.add(report.formula1.totalSend)
            f1Keep = f1Keep.add(report.formula1.totalKeep)
            f1Profit = f1Profit.add(sF1.profit)

            f2WinKeep = f2WinKeep.add(typeWinKeep2)
            f2WinSend = f2WinSend.add(typeWinSend2)
            f2Send = f2Send.add(report.formula2.totalSend)
            f2Keep = f2Keep.add(report.formula2.totalKeep)
            f2Profit = f2Profit.add(sF2.profit)

            f3WinKeep = f3WinKeep.add(typeWinKeep3)
            f3WinSend = f3WinSend.add(typeWinSend3)
            f3Send = f3Send.add(report.formula3.totalSend)
            f3Keep = f3Keep.add(report.formula3.totalKeep)
            f3Profit = f3Profit.add(sF3.profit)
        }

        return PrizeSettlementResult(
            results = results,
            toadAdjustment = toadAdjustment,
            overallAllIn = PrizeModeSummary("รับเองหมด", allSell, allWin, BigDecimal.ZERO, allWin, BigDecimal.ZERO, BigDecimal.ZERO, allSell, allProfit, allProfit.add(toadAdjustment)),
            overallFormula1 = PrizeModeSummary("สูตร 1", allSell, f1WinKeep, f1WinSend, allWin, f1Send, f1Send.subtract(f1WinSend), f1Keep, f1Profit, f1Profit.add(toadAdjustment)),
            overallFormula2 = PrizeModeSummary("สูตร 2", allSell, f2WinKeep, f2WinSend, allWin, f2Send, f2Send.subtract(f2WinSend), f2Keep, f2Profit, f2Profit.add(toadAdjustment)),
            overallFormula3 = PrizeModeSummary("สูตร 3", allSell, f3WinKeep, f3WinSend, allWin, f3Send, f3Send.subtract(f3WinSend), f3Keep, f3Profit, f3Profit.add(toadAdjustment)),
            breakdowns = breakdowns,
        )
    }

    /**
     * Computes worst-case winning numbers matching Module9.maxcase.
     */
    fun findMaxCase(reports: Map<BetType, RiskCutReport>): DrawResults {
        val twoUp = requireNotNull(reports[BetType.TwoUp]).rows[0].numberText
        val twoDown = requireNotNull(reports[BetType.TwoDown]).rows[0].numberText
        val threeUp = requireNotNull(reports[BetType.ThreeUp]).rows[0].numberText
        val td = requireNotNull(reports[BetType.ThreeDown]).rows

        return DrawResults(
            twoUp = twoUp,
            twoDown = twoDown,
            threeUp = threeUp,
            threeDown1 = td.getOrNull(0)?.numberText ?: "-",
            threeDown2 = td.getOrNull(1)?.numberText ?: "-",
            threeDown3 = td.getOrNull(2)?.numberText ?: "-",
            threeDown4 = td.getOrNull(3)?.numberText ?: "-",
            runTwo1 = twoUp[0].toString(),
            runTwo2 = twoUp[1].toString(),
            runThree1 = threeUp[0].toString(),
            runThree2 = threeUp[1].toString(),
            runThree3 = threeUp[2].toString(),
        )
    }

    companion object {
        fun getWinningNumbers(results: DrawResults, betType: BetType): List<String> {
            val digitLen = betType.digitLength
            val raw: List<String?> = when (betType) {
                BetType.TwoUp -> listOf(results.twoUp)
                BetType.TwoDown -> listOf(results.twoDown)
                BetType.ThreeUp -> listOf(results.threeUp)
                BetType.ThreeDown -> listOf(results.threeDown1, results.threeDown2, results.threeDown3, results.threeDown4)
                BetType.RunTwo -> listOf(results.runTwo1, results.runTwo2)
                BetType.RunThree -> listOf(results.runThree1, results.runThree2, results.runThree3)
                else -> emptyList()
            }
            return raw.mapNotNull { item ->
                if (DrawResults.isSet(item)) {
                    LotteryNumber.tryParse(item, digitLen).getOrNull()?.value
                } else {
                    null
                }
            }
        }
    }
}
