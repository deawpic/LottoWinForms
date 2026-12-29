package com.lotto.domain.repository

import com.lotto.domain.enums.BetType
import com.lotto.domain.enums.EntryMode
import com.lotto.domain.enums.PeriodStatus
import com.lotto.domain.enums.RiskFormula
import com.lotto.domain.model.AuditLogEntry
import com.lotto.domain.model.BetLine
import com.lotto.domain.model.BetLineDraft
import com.lotto.domain.model.BetSlip
import com.lotto.domain.model.BetTotals
import com.lotto.domain.model.Customer
import com.lotto.domain.model.DeleteResult
import com.lotto.domain.model.DrawPeriod
import com.lotto.domain.model.DrawResults
import com.lotto.domain.model.ImportSummary
import com.lotto.domain.model.NumberAggregate
import com.lotto.domain.model.NumberLimit
import com.lotto.domain.model.RiskCutConfig
import com.lotto.domain.model.SlipImportItem
import com.lotto.domain.service.CustomerLedgerReport
import com.lotto.domain.service.PrizeSettlementResult
import com.lotto.domain.service.RiskCutReport
import java.io.InputStream
import java.io.OutputStream
import java.math.BigDecimal

interface LottoRepository {
    suspend fun initializeDatabase()

    // Draw periods
    suspend fun getPeriods(): List<DrawPeriod>
    suspend fun getPeriodById(periodId: Long): DrawPeriod?
    suspend fun createPeriod(periodCode: String, title: String): DrawPeriod
    suspend fun updatePeriodStatus(periodId: Long, status: PeriodStatus)

    // Rates & Limits
    suspend fun getPayoutRates(periodId: Long): Map<BetType, Int>
    suspend fun savePayoutRates(periodId: Long, rates: Map<BetType, Int>)
    suspend fun getNumberLimits(periodId: Long, digitLength: Int): List<NumberLimit>
    suspend fun upsertNumberLimit(periodId: Long, digitLength: Int, numberText: String, multiplier: BigDecimal)
    suspend fun deleteNumberLimit(periodId: Long, digitLength: Int, numberText: String)
    suspend fun replaceNumberLimits(periodId: Long, limits: List<NumberLimit>)

    // Bets & Slips
    suspend fun insertSlipWithLines(
        periodId: Long,
        customerName: String,
        entryMode: EntryMode,
        rawInput: String,
        lines: List<BetLineDraft>,
    ): Long

    suspend fun bulkImportBets(periodId: Long, slips: List<SlipImportItem>): Int
    suspend fun deleteSlipsByEntryMode(periodId: Long, mode: EntryMode): Int

    suspend fun getBetLines(
        periodId: Long,
        betType: BetType? = null,
        customerFilter: String? = null,
        numberFilter: String? = null,
    ): List<BetLine>

    suspend fun getRecentSlips(periodId: Long, limit: Int = 200): List<BetSlip>
    suspend fun deleteLastSlip(periodId: Long): Int
    suspend fun deleteSlip(periodId: Long, slipId: Long): Int
    suspend fun deleteBetLines(periodId: Long, lineIds: List<Long>): DeleteResult
    suspend fun clearBets(periodId: Long, betType: BetType?): DeleteResult
    suspend fun getBetTotals(periodId: Long, betType: BetType? = null): BetTotals

    // Aggregations
    suspend fun getNumberAggregates(periodId: Long, betType: BetType): List<NumberAggregate>
    suspend fun getToadAdjustmentTotal(periodId: Long): BigDecimal

    // Risk cut configs
    suspend fun getRiskCutConfig(periodId: Long, betType: BetType): RiskCutConfig?
    suspend fun saveRiskCutConfig(periodId: Long, betType: BetType, rankValue: Int, selectedFormula: RiskFormula)

    // Draw results (12 slots)
    suspend fun getDrawResults(periodId: Long): DrawResults
    suspend fun saveDrawResults(periodId: Long, results: DrawResults)

    // Customers & Audit
    suspend fun getCustomers(): List<Customer>
    suspend fun logAudit(periodId: Long?, action: String, detailJson: String)
    suspend fun getAuditLogs(periodId: Long?, limit: Int = 100): List<AuditLogEntry>

    fun getDatabasePath(): String
    suspend fun closeConnections()
}

interface BackupService {
    suspend fun createInternalBackup(reasonTag: String = "manual"): String
    suspend fun exportBackupToStream(reasonTag: String, outputStream: OutputStream): String
    suspend fun restoreBackupFromStream(inputStream: InputStream): String
    suspend fun listBackups(): List<String>
    fun getLastBackupTimeText(): String?
}

interface LegacyXlsmImporter {
    suspend fun import(
        inputStream: InputStream,
        targetPeriodId: Long,
        replaceExistingImports: Boolean = true,
    ): ImportSummary
}

interface ReportExporter {
    suspend fun exportCutReportXlsx(report: RiskCutReport, outputStream: OutputStream)
    suspend fun exportPrizeReportXlsx(result: PrizeSettlementResult, outputStream: OutputStream)
    suspend fun exportCustomerLedgerXlsx(report: CustomerLedgerReport, outputStream: OutputStream)

    suspend fun exportCutReportPdf(report: RiskCutReport, outputStream: OutputStream)
    suspend fun exportPrizeReportPdf(result: PrizeSettlementResult, outputStream: OutputStream)
    suspend fun exportCustomerLedgerPdf(report: CustomerLedgerReport, outputStream: OutputStream)
}
