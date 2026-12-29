package com.lotto.domain.service

import com.lotto.domain.enums.BetType
import java.math.BigDecimal

/**
 * Effective payout rate calculator matching RATELIMIT!B3:C9, E:F, and H:I.
 */
object PayoutCalculator {
    val defaultBaseRates: Map<BetType, Int> = mapOf(
        BetType.TwoUp to 60,
        BetType.TwoDown to 60,
        BetType.ThreeUp to 500,
        BetType.ThreeDown to 120,
        BetType.RunTwo to 3,
        BetType.RunThree to 2,
        BetType.ThreeToad to 100,
    )

    fun getEffectiveRate(
        betType: BetType,
        numberText: String,
        baseRate: BigDecimal,
        limitsForDigitLength: Map<String, BigDecimal>?,
    ): BigDecimal {
        if (betType == BetType.RunTwo || betType == BetType.RunThree) {
            return baseRate
        }
        val multiplier = limitsForDigitLength?.get(numberText) ?: return baseRate
        return baseRate.multiply(multiplier)
    }

    fun getMultiplier(
        betType: BetType,
        numberText: String,
        limitsForDigitLength: Map<String, BigDecimal>?,
    ): BigDecimal {
        if (betType == BetType.RunTwo || betType == BetType.RunThree) {
            return BigDecimal.ONE
        }
        return limitsForDigitLength?.get(numberText) ?: BigDecimal.ONE
    }
}
