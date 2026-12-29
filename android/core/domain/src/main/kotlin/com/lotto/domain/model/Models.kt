package com.lotto.domain.model

import com.lotto.domain.enums.BetType
import com.lotto.domain.enums.EntryMode
import com.lotto.domain.enums.PeriodStatus
import com.lotto.domain.enums.RiskFormula
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Scaled-integer conversion for exact SQLite STRICT storage (1 baht = 10,000 units).
 * Matches WinForms Lotto.Domain.Entities.MoneyScale byte-for-byte.
 */
object MoneyScale {
    const val FACTOR: Long = 10_000L
    private val FACTOR_BD: BigDecimal = BigDecimal.valueOf(FACTOR)

    fun toScaled(baht: BigDecimal): Long =
        baht.multiply(FACTOR_BD).setScale(0, RoundingMode.HALF_UP).longValueExact()

    fun fromScaled(scaled: Long): BigDecimal =
        BigDecimal.valueOf(scaled).divide(FACTOR_BD, 4, RoundingMode.HALF_UP).stripTrailingZeros()
            .let { if (it.scale() < 0) it.setScale(0) else it }

    fun multiplierToBps(multiplier: BigDecimal): Int =
        multiplier.multiply(FACTOR_BD).setScale(0, RoundingMode.HALF_UP).intValueExact()

    fun bpsToMultiplier(bps: Int): BigDecimal =
        BigDecimal.valueOf(bps.toLong()).divide(FACTOR_BD, 4, RoundingMode.HALF_UP).stripTrailingZeros()
            .let { if (it.scale() < 0) it.setScale(0) else it }
}

data class DrawPeriod(
    val id: Long,
    val periodCode: String,
    val title: String,
    val status: PeriodStatus,
    val createdAt: String,
    val updatedAt: String,
)

data class PayoutRate(
    val periodId: Long,
    val betType: BetType,
    val baseRate: Int,
    val updatedAt: String,
)

data class NumberLimit(
    val periodId: Long,
    val digitLength: Int,
    val numberText: String,
    val multiplier: BigDecimal,
) {
    val multiplierBps: Int get() = MoneyScale.multiplierToBps(multiplier)
}

data class Customer(
    val id: Long,
    val name: String,
    val note: String,
    val createdAt: String,
)

data class BetSlip(
    val id: Long,
    val periodId: Long,
    val customerId: Long,
    val customerName: String,
    val entryMode: EntryMode,
    val rawInput: String,
    val createdAt: String,
)

data class BetLineDraft(
    val betType: BetType,
    val numberText: String,
    val amount: BigDecimal,
)

data class BetLine(
    val id: Long,
    val periodId: Long,
    val slipId: Long,
    val customerId: Long,
    val customerName: String,
    val betType: BetType,
    val numberText: String,
    val amount: BigDecimal,
    val createdAt: String,
)

data class NumberAggregate(
    val numberText: String,
    val totalSell: BigDecimal,
)

data class RiskCutConfig(
    val periodId: Long,
    val betType: BetType,
    val rankValue: Int,
    val selectedFormula: RiskFormula,
    val updatedAt: String,
)

data class DrawResults(
    val twoUp: String? = null,
    val twoDown: String? = null,
    val threeUp: String? = null,
    val threeDown1: String? = null,
    val threeDown2: String? = null,
    val threeDown3: String? = null,
    val threeDown4: String? = null,
    val runTwo1: String? = null,
    val runTwo2: String? = null,
    val runThree1: String? = null,
    val runThree2: String? = null,
    val runThree3: String? = null,
) {
    fun toSlotPairs(): List<Pair<String, String>> = listOf(
        "TWO_UP" to normalizeSlot(twoUp),
        "TWO_DOWN" to normalizeSlot(twoDown),
        "THREE_UP" to normalizeSlot(threeUp),
        "THREE_DOWN_1" to normalizeSlot(threeDown1),
        "THREE_DOWN_2" to normalizeSlot(threeDown2),
        "THREE_DOWN_3" to normalizeSlot(threeDown3),
        "THREE_DOWN_4" to normalizeSlot(threeDown4),
        "RUN_TWO_1" to normalizeSlot(runTwo1),
        "RUN_TWO_2" to normalizeSlot(runTwo2),
        "RUN_THREE_1" to normalizeSlot(runThree1),
        "RUN_THREE_2" to normalizeSlot(runThree2),
        "RUN_THREE_3" to normalizeSlot(runThree3),
    )

    companion object {
        val Empty = DrawResults()

        fun normalizeSlot(value: String?): String {
            if (value.isNullOrBlank()) return "-"
            val trimmed = value.trim()
            return if (trimmed == "-") "-" else trimmed
        }

        fun isSet(value: String?): Boolean =
            !value.isNullOrBlank() && value.trim() != "-"
    }
}

data class AuditLogEntry(
    val id: Long,
    val periodId: Long?,
    val action: String,
    val detailJson: String,
    val createdAt: String,
)

data class ImportSummary(
    val payoutRatesImported: Int,
    val limitsImported: Int,
    val betLinesImported: Int,
    val resultsImported: Int,
    val warnings: List<String>,
)

data class DeleteResult(
    val deletedRows: Int,
    val deletedAmount: BigDecimal,
)

data class BetTotals(
    val count: Int,
    val totalAmount: BigDecimal,
)

data class SlipImportItem(
    val customerName: String,
    val mode: EntryMode,
    val rawInput: String,
    val lines: List<BetLineDraft>,
)
