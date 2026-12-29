package com.lotto.domain.validator

import com.lotto.domain.enums.BetType
import java.math.BigDecimal

/**
 * Strict parse-once validators rejecting partial parses, negative/zero amounts, and invalid ranks.
 */
object InputValidator {
    fun parsePositiveAmount(raw: String?, allowZero: Boolean = false): Result<BigDecimal> {
        if (raw.isNullOrBlank()) {
            return if (allowZero) {
                Result.success(BigDecimal.ZERO)
            } else {
                Result.failure(IllegalArgumentException("กรุณากรอกจำนวนเงิน"))
            }
        }
        val cleaned = raw.trim().replace(",", "")
        val parsed = cleaned.toBigDecimalOrNull()
            ?: return Result.failure(IllegalArgumentException("จำนวนเงินไม่ถูกต้อง: '$raw'"))

        if (allowZero) {
            if (parsed.compareTo(BigDecimal.ZERO) < 0) {
                return Result.failure(IllegalArgumentException("จำนวนเงินต้องไม่ติดลบ"))
            }
        } else {
            if (parsed.compareTo(BigDecimal.ZERO) <= 0) {
                return Result.failure(IllegalArgumentException("จำนวนเงินต้องมากกว่า 0"))
            }
        }
        return Result.success(parsed)
    }

    fun parseMultiplier(raw: String?): Result<BigDecimal> {
        if (raw.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("กรุณากรอกตัวคูณ (0–1)"))
        }
        val parsed = raw.trim().toBigDecimalOrNull()
            ?: return Result.failure(IllegalArgumentException("ตัวคูณไม่ถูกต้อง: '$raw'"))
        if (parsed.compareTo(BigDecimal.ZERO) < 0 || parsed.compareTo(BigDecimal.ONE) > 0) {
            return Result.failure(IllegalArgumentException("ตัวคูณต้องอยู่ระหว่าง 0.0 ถึง 1.0"))
        }
        return Result.success(parsed)
    }

    fun parseRank(raw: String?, betType: BetType): Result<Int> {
        val max = betType.numberSpaceSize
        val parsed = raw?.trim()?.toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("กรุณากรอกอันดับ (1–$max)"))
        if (parsed !in 1..max) {
            return Result.failure(IllegalArgumentException("อันดับต้องอยู่ระหว่าง 1 ถึง $max"))
        }
        return Result.success(parsed)
    }

    fun parseNonNegativeInt(raw: String?, label: String): Result<Int> {
        val parsed = raw?.trim()?.toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("$label ไม่ถูกต้อง"))
        if (parsed < 0) {
            return Result.failure(IllegalArgumentException("$label ต้องไม่ติดลบ"))
        }
        return Result.success(parsed)
    }
}
