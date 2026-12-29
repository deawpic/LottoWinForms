package com.lotto.domain.service

import com.lotto.domain.enums.BetType
import com.lotto.domain.model.BetLineDraft
import com.lotto.domain.value.LotteryNumber
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Expands fast-entry rows into concrete bet lines matching Module3 / NG rules.
 * Fixes the legacy triple-digit "111" copy bug via unique sorted permutations.
 */
class NumberExpansionService {
    private val defaultToadRatio = BigDecimal("0.2")

    fun expandTwoDigit(
        rawNumber: String,
        upAmount: BigDecimal,
        downAmount: BigDecimal,
    ): List<BetLineDraft> {
        val num = LotteryNumber.normalize(rawNumber, 2)
        return buildList(2) {
            if (upAmount.compareTo(BigDecimal.ZERO) > 0) {
                add(BetLineDraft(BetType.TwoUp, num, upAmount))
            }
            if (downAmount.compareTo(BigDecimal.ZERO) > 0) {
                add(BetLineDraft(BetType.TwoDown, num, downAmount))
            }
        }
    }

    fun expandThreeDigitWithToad(
        rawNumber: String,
        upAmount: BigDecimal,
        toadAmount: BigDecimal,
        downAmount: BigDecimal,
        rateThreeUp: BigDecimal,
        rateThreeToad: BigDecimal,
    ): List<BetLineDraft> {
        val num = LotteryNumber.normalize(rawNumber, 3)
        return buildList(8) {
            if (upAmount.compareTo(BigDecimal.ZERO) > 0) {
                add(BetLineDraft(BetType.ThreeUp, num, upAmount))
            }
            if (toadAmount.compareTo(BigDecimal.ZERO) > 0) {
                val perms = getUniquePermutations(num)
                val ratio = if (rateThreeUp.compareTo(BigDecimal.ZERO) > 0) {
                    rateThreeToad.divide(rateThreeUp, MathContext.DECIMAL128)
                } else {
                    defaultToadRatio
                }
                val perPerm = toadAmount.multiply(ratio).setScale(4, RoundingMode.HALF_UP)
                for (p in perms) {
                    add(BetLineDraft(BetType.ThreeUp, p, perPerm))
                }
                val bookedTotal = perPerm.multiply(BigDecimal.valueOf(perms.size.toLong()))
                val adjustment = toadAmount.subtract(bookedTotal)
                if (adjustment.compareTo(BigDecimal.ZERO) != 0) {
                    add(BetLineDraft(BetType.ThreeToadAdj, num, adjustment))
                }
            }
            if (downAmount.compareTo(BigDecimal.ZERO) > 0) {
                add(BetLineDraft(BetType.ThreeDown, num, downAmount))
            }
        }
    }

    fun expandThreeDigitPerm(
        rawNumber: String,
        upAmount: BigDecimal,
        downAmount: BigDecimal,
    ): List<BetLineDraft> {
        val num = LotteryNumber.normalize(rawNumber, 3)
        val perms = getUniquePermutations(num)
        return buildList(perms.size * 2) {
            if (upAmount.compareTo(BigDecimal.ZERO) > 0) {
                for (p in perms) add(BetLineDraft(BetType.ThreeUp, p, upAmount))
            }
            if (downAmount.compareTo(BigDecimal.ZERO) > 0) {
                for (p in perms) add(BetLineDraft(BetType.ThreeDown, p, downAmount))
            }
        }
    }

    fun expandRun(
        rawDigit: String,
        runTwoAmount: BigDecimal,
        runThreeAmount: BigDecimal,
    ): List<BetLineDraft> {
        val digit = LotteryNumber.normalize(rawDigit, 1)
        return buildList(2) {
            if (runTwoAmount.compareTo(BigDecimal.ZERO) > 0) {
                add(BetLineDraft(BetType.RunTwo, digit, runTwoAmount))
            }
            if (runThreeAmount.compareTo(BigDecimal.ZERO) > 0) {
                add(BetLineDraft(BetType.RunThree, digit, runThreeAmount))
            }
        }
    }

    fun expandDoor19(
        rawDigit: String,
        upAmount: BigDecimal,
        downAmount: BigDecimal,
    ): List<BetLineDraft> {
        val d = LotteryNumber.normalize(rawDigit, 1)[0]
        val ordered = sortedSetOf<String>()
        for (i in 0..9) {
            ordered.add("$d$i")
            ordered.add("$i$d")
        }
        return buildList(ordered.size * 2) {
            if (upAmount.compareTo(BigDecimal.ZERO) > 0) {
                for (n in ordered) add(BetLineDraft(BetType.TwoUp, n, upAmount))
            }
            if (downAmount.compareTo(BigDecimal.ZERO) > 0) {
                for (n in ordered) add(BetLineDraft(BetType.TwoDown, n, downAmount))
            }
        }
    }

    companion object {
        /**
         * Returns 1 (triple), 3 (double), or 6 (distinct) unique permutations in deterministic ascending order.
         */
        fun getUniquePermutations(threeDigits: String): List<String> {
            val n = LotteryNumber.normalize(threeDigits, 3)
            val a = n[0]
            val b = n[1]
            val c = n[2]
            return sortedSetOf(
                "$a$b$c",
                "$a$c$b",
                "$b$a$c",
                "$b$c$a",
                "$c$a$b",
                "$c$b$a",
            ).toList()
        }
    }
}
