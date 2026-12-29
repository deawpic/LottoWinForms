package com.lotto.domain.service

import com.lotto.domain.enums.BetType
import com.lotto.domain.model.BetLine
import com.lotto.domain.model.DrawResults
import java.math.BigDecimal

data class CustomerLedgerRow(
    val customerId: Long,
    val customerName: String,
    val totalPurchase: BigDecimal,
    val totalPayout: BigDecimal,
    val netBalance: BigDecimal, // positive = customer owes house; negative = house owes customer
)

data class CustomerLedgerReport(
    val totalPurchaseAll: BigDecimal,
    val totalPayoutAll: BigDecimal,
    val totalReceivable: BigDecimal,
    val totalPayable: BigDecimal,
    val customersToPayCount: Int,
    val netOverall: BigDecimal,
    val rows: List<CustomerLedgerRow>,
)

/**
 * Builds DBTP/DB customer debt and prize settlement summaries.
 */
class CustomerLedgerEngine {
    private class Acc(
        val name: String,
        var purchase: BigDecimal = BigDecimal.ZERO,
        var payout: BigDecimal = BigDecimal.ZERO,
    )

    fun calculate(
        betLines: List<BetLine>,
        results: DrawResults,
        baseRates: Map<BetType, Int>,
        twoDigitLimits: Map<String, BigDecimal>,
        threeDigitLimits: Map<String, BigDecimal>,
    ): CustomerLedgerReport {
        val winningByType = BetType.cutEligibleTypes.associateWith { bt ->
            PrizeSettlementEngine.getWinningNumbers(results, bt).toSet()
        }

        val map = LinkedHashMap<Long, Acc>()
        for (line in betLines) {
            val acc = map.getOrPut(line.customerId) { Acc(line.customerName) }
            acc.purchase = acc.purchase.add(line.amount)

            if (line.betType != BetType.ThreeToadAdj) {
                val winners = winningByType[line.betType]
                if (winners != null && winners.contains(line.numberText)) {
                    val baseRateInt = baseRates[line.betType] ?: PayoutCalculator.defaultBaseRates[line.betType] ?: 0
                    val limits = when (line.betType.digitLength) {
                        2 -> twoDigitLimits
                        3 -> threeDigitLimits
                        else -> null
                    }
                    val effRate = PayoutCalculator.getEffectiveRate(
                        line.betType,
                        line.numberText,
                        BigDecimal.valueOf(baseRateInt.toLong()),
                        limits,
                    )
                    acc.payout = acc.payout.add(line.amount.multiply(effRate))
                }
            }
        }

        val rows = map.entries
            .map { (id, acc) ->
                CustomerLedgerRow(
                    customerId = id,
                    customerName = acc.name,
                    totalPurchase = acc.purchase,
                    totalPayout = acc.payout,
                    netBalance = acc.purchase.subtract(acc.payout),
                )
            }
            .sortedBy { it.customerName.lowercase() }

        val totalPurchase = rows.fold(BigDecimal.ZERO) { sum, r -> sum.add(r.totalPurchase) }
        val totalPayout = rows.fold(BigDecimal.ZERO) { sum, r -> sum.add(r.totalPayout) }
        val totalReceivable = rows
            .filter { it.netBalance.compareTo(BigDecimal.ZERO) > 0 }
            .fold(BigDecimal.ZERO) { sum, r -> sum.add(r.netBalance) }
        val totalPayable = rows
            .filter { it.netBalance.compareTo(BigDecimal.ZERO) < 0 }
            .fold(BigDecimal.ZERO) { sum, r -> sum.add(r.netBalance.negate()) }
        val toPayCount = rows.count { it.netBalance.compareTo(BigDecimal.ZERO) < 0 }

        return CustomerLedgerReport(
            totalPurchaseAll = totalPurchase,
            totalPayoutAll = totalPayout,
            totalReceivable = totalReceivable,
            totalPayable = totalPayable,
            customersToPayCount = toPayCount,
            netOverall = totalPurchase.subtract(totalPayout),
            rows = rows,
        )
    }
}
