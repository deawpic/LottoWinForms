package com.lotto.domain.value

/**
 * Validated zero-padded lottery number string (e.g. "05", "007", "3").
 * Preserves leading zeros across domain, SQLite, and Excel layers.
 */
@JvmInline
value class LotteryNumber private constructor(val value: String) {
    val digitLength: Int get() = value.length

    override fun toString(): String = value

    companion object {
        fun tryParse(raw: String?, digitLength: Int): Result<LotteryNumber> {
            if (digitLength !in 1..3) {
                return Result.failure(IllegalArgumentException("จำนวนหลักต้องเป็น 1, 2 หรือ 3 หลัก"))
            }
            if (raw.isNullOrBlank()) {
                return Result.failure(IllegalArgumentException("กรุณากรอกเลข $digitLength หลัก"))
            }
            val trimmed = raw.trim()
            if (trimmed.length > digitLength || !trimmed.all { it in '0'..'9' }) {
                return Result.failure(IllegalArgumentException("เลขต้องเป็นตัวเลข 0-9 ไม่เกิน $digitLength หลัก"))
            }
            return Result.success(LotteryNumber(trimmed.padStart(digitLength, '0')))
        }

        fun fromInt(number: Int, digitLength: Int): LotteryNumber {
            require(digitLength in 1..3) { "digitLength must be 1, 2, or 3" }
            val max = when (digitLength) {
                1 -> 9
                2 -> 99
                else -> 999
            }
            require(number in 0..max) { "Number must be between 0 and $max." }
            return LotteryNumber(number.toString().padStart(digitLength, '0'))
        }

        fun normalize(raw: String, digitLength: Int): String =
            tryParse(raw, digitLength).getOrThrow().value
    }
}
