package com.lotto.data.db

import androidx.sqlite.SQLiteConnection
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
import com.lotto.domain.model.MoneyScale
import com.lotto.domain.model.NumberAggregate
import com.lotto.domain.model.NumberLimit
import com.lotto.domain.model.RiskCutConfig
import com.lotto.domain.model.SlipImportItem
import com.lotto.domain.repository.LottoRepository
import com.lotto.domain.service.PayoutCalculator
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

class LottoRepositoryImpl(
    private val factory: SqliteConnectionFactory,
) : LottoRepository {

    private fun nowIso(): String = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    override suspend fun initializeDatabase() {
        SchemaMigrator.migrate(factory)
        val existing = getPeriods()
        if (existing.isEmpty()) {
            val today = LocalDate.now()
            createPeriod(today.toString(), "งวดวันที่ $today")
        }
    }

    override suspend fun getPeriods(): List<DrawPeriod> =
        factory.withReadConnection { conn ->
            conn.prepare(
                "SELECT id, period_code, title, status, created_at, updated_at FROM draw_periods ORDER BY id DESC;",
            ).use { stmt ->
                buildList {
                    while (stmt.step()) {
                        add(
                            DrawPeriod(
                                id = stmt.getLong(0),
                                periodCode = stmt.getText(1),
                                title = stmt.getText(2),
                                status = PeriodStatus.parseDbCode(stmt.getText(3)),
                                createdAt = stmt.getText(4),
                                updatedAt = stmt.getText(5),
                            ),
                        )
                    }
                }
            }
        }

    override suspend fun getPeriodById(periodId: Long): DrawPeriod? =
        factory.withReadConnection { conn ->
            conn.prepare(
                "SELECT id, period_code, title, status, created_at, updated_at FROM draw_periods WHERE id = ?;",
            ).use { stmt ->
                stmt.bindLong(1, periodId)
                if (stmt.step()) {
                    DrawPeriod(
                        id = stmt.getLong(0),
                        periodCode = stmt.getText(1),
                        title = stmt.getText(2),
                        status = PeriodStatus.parseDbCode(stmt.getText(3)),
                        createdAt = stmt.getText(4),
                        updatedAt = stmt.getText(5),
                    )
                } else {
                    null
                }
            }
        }

    override suspend fun createPeriod(periodCode: String, title: String): DrawPeriod =
        factory.runInImmediateTransaction { conn ->
            val now = nowIso()
            conn.prepare(
                "INSERT INTO draw_periods (period_code, title, status, created_at, updated_at) VALUES (?, ?, 'OPEN', ?, ?);",
            ).use { stmt ->
                stmt.bindText(1, periodCode.trim())
                stmt.bindText(2, title.trim())
                stmt.bindText(3, now)
                stmt.bindText(4, now)
                stmt.step()
            }
            val periodId = lastInsertRowId(conn)

            // Seed default payout rates matching RATELIMIT!B3:C9
            conn.prepare(
                "INSERT INTO payout_rates (period_id, bet_type, base_rate, updated_at) VALUES (?, ?, ?, ?);",
            ).use { stmt ->
                for ((bt, rate) in PayoutCalculator.defaultBaseRates) {
                    stmt.reset()
                    stmt.bindLong(1, periodId)
                    stmt.bindText(2, bt.dbCode)
                    stmt.bindLong(3, rate.toLong())
                    stmt.bindText(4, now)
                    stmt.step()
                }
            }

            // Seed default risk cut configs
            conn.prepare(
                "INSERT INTO risk_cut_configs (period_id, bet_type, rank_value, selected_formula, updated_at) VALUES (?, ?, ?, 1, ?);",
            ).use { stmt ->
                for (bt in BetType.cutEligibleTypes) {
                    stmt.reset()
                    stmt.bindLong(1, periodId)
                    stmt.bindText(2, bt.dbCode)
                    stmt.bindLong(3, bt.defaultRank.toLong())
                    stmt.bindText(4, now)
                    stmt.step()
                }
            }

            DrawPeriod(periodId, periodCode.trim(), title.trim(), PeriodStatus.Open, now, now)
        }

    override suspend fun updatePeriodStatus(periodId: Long, status: PeriodStatus) {
        factory.runInImmediateTransaction { conn ->
            conn.prepare("UPDATE draw_periods SET status = ?, updated_at = ? WHERE id = ?;").use { stmt ->
                stmt.bindText(1, status.dbCode)
                stmt.bindText(2, nowIso())
                stmt.bindLong(3, periodId)
                stmt.step()
            }
        }
    }

    override suspend fun getPayoutRates(periodId: Long): Map<BetType, Int> =
        factory.withReadConnection { conn ->
            val result = PayoutCalculator.defaultBaseRates.toMutableMap()
            conn.prepare("SELECT bet_type, base_rate FROM payout_rates WHERE period_id = ?;").use { stmt ->
                stmt.bindLong(1, periodId)
                while (stmt.step()) {
                    result[BetType.parseDbCode(stmt.getText(0))] = stmt.getLong(1).toInt()
                }
            }
            result
        }

    override suspend fun savePayoutRates(periodId: Long, rates: Map<BetType, Int>) {
        factory.runInImmediateTransaction { conn ->
            val now = nowIso()
            conn.prepare(
                """
                INSERT INTO payout_rates (period_id, bet_type, base_rate, updated_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(period_id, bet_type) DO UPDATE SET base_rate = excluded.base_rate, updated_at = excluded.updated_at;
                """.trimIndent(),
            ).use { stmt ->
                for ((bt, rate) in rates) {
                    stmt.reset()
                    stmt.bindLong(1, periodId)
                    stmt.bindText(2, bt.dbCode)
                    stmt.bindLong(3, rate.toLong())
                    stmt.bindText(4, now)
                    stmt.step()
                }
            }
        }
    }

    override suspend fun getNumberLimits(periodId: Long, digitLength: Int): List<NumberLimit> =
        factory.withReadConnection { conn ->
            conn.prepare(
                "SELECT number_text, multiplier_bps FROM number_limits WHERE period_id = ? AND digit_length = ? ORDER BY number_text ASC;",
            ).use { stmt ->
                stmt.bindLong(1, periodId)
                stmt.bindLong(2, digitLength.toLong())
                buildList {
                    while (stmt.step()) {
                        add(
                            NumberLimit(
                                periodId = periodId,
                                digitLength = digitLength,
                                numberText = stmt.getText(0),
                                multiplier = MoneyScale.bpsToMultiplier(stmt.getLong(1).toInt()),
                            ),
                        )
                    }
                }
            }
        }

    override suspend fun upsertNumberLimit(periodId: Long, digitLength: Int, numberText: String, multiplier: BigDecimal) {
        factory.runInImmediateTransaction { conn ->
            conn.prepare(
                """
                INSERT INTO number_limits (period_id, digit_length, number_text, multiplier_bps)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(period_id, digit_length, number_text) DO UPDATE SET multiplier_bps = excluded.multiplier_bps;
                """.trimIndent(),
            ).use { stmt ->
                stmt.bindLong(1, periodId)
                stmt.bindLong(2, digitLength.toLong())
                stmt.bindText(3, numberText)
                stmt.bindLong(4, MoneyScale.multiplierToBps(multiplier).toLong())
                stmt.step()
            }
        }
    }

    override suspend fun deleteNumberLimit(periodId: Long, digitLength: Int, numberText: String) {
        factory.runInImmediateTransaction { conn ->
            conn.prepare(
                "DELETE FROM number_limits WHERE period_id = ? AND digit_length = ? AND number_text = ?;",
            ).use { stmt ->
                stmt.bindLong(1, periodId)
                stmt.bindLong(2, digitLength.toLong())
                stmt.bindText(3, numberText)
                stmt.step()
            }
        }
    }

    override suspend fun replaceNumberLimits(periodId: Long, limits: List<NumberLimit>) {
        factory.runInImmediateTransaction { conn ->
            conn.prepare("DELETE FROM number_limits WHERE period_id = ?;").use { stmt ->
                stmt.bindLong(1, periodId)
                stmt.step()
            }
            if (limits.isNotEmpty()) {
                conn.prepare(
                    "INSERT INTO number_limits (period_id, digit_length, number_text, multiplier_bps) VALUES (?, ?, ?, ?);",
                ).use { stmt ->
                    for (lim in limits) {
                        stmt.reset()
                        stmt.bindLong(1, periodId)
                        stmt.bindLong(2, lim.digitLength.toLong())
                        stmt.bindText(3, lim.numberText)
                        stmt.bindLong(4, lim.multiplierBps.toLong())
                        stmt.step()
                    }
                }
            }
        }
    }

    override suspend fun insertSlipWithLines(
        periodId: Long,
        customerName: String,
        entryMode: EntryMode,
        rawInput: String,
        lines: List<BetLineDraft>,
    ): Long = factory.runInImmediateTransaction { conn ->
        val now = nowIso()
        val customerId = getOrCreateCustomerId(conn, customerName.ifBlank { "ไม่ระบุชื่อ" }, now)
        val slipId = insertSlip(conn, periodId, customerId, entryMode, rawInput, now)
        insertLines(conn, periodId, slipId, customerId, lines, now)
        slipId
    }

    override suspend fun bulkImportBets(periodId: Long, slips: List<SlipImportItem>): Int =
        factory.runInImmediateTransaction { conn ->
            val now = nowIso()
            val customerCache = HashMap<String, Long>()
            var totalLines = 0
            for (item in slips) {
                if (item.lines.isEmpty()) continue
                val cleanName = item.customerName.trim().ifBlank { "นำเข้าจาก Excel" }
                val customerId = customerCache.getOrPut(cleanName.lowercase()) {
                    getOrCreateCustomerId(conn, cleanName, now)
                }
                val slipId = insertSlip(conn, periodId, customerId, item.mode, item.rawInput, now)
                insertLines(conn, periodId, slipId, customerId, item.lines, now)
                totalLines += item.lines.size
            }
            totalLines
        }

    override suspend fun deleteSlipsByEntryMode(periodId: Long, mode: EntryMode): Int =
        factory.runInImmediateTransaction { conn ->
            conn.prepare(
                "DELETE FROM bet_lines WHERE slip_id IN (SELECT id FROM bet_slips WHERE period_id = ? AND entry_mode = ?);",
            ).use { stmt ->
                stmt.bindLong(1, periodId)
                stmt.bindText(2, mode.dbCode)
                stmt.step()
            }
            var deleted = 0
            conn.prepare("SELECT changes();").use { stmt ->
                if (stmt.step()) deleted = stmt.getLong(0).toInt()
            }
            conn.prepare("DELETE FROM bet_slips WHERE period_id = ? AND entry_mode = ?;").use { stmt ->
                stmt.bindLong(1, periodId)
                stmt.bindText(2, mode.dbCode)
                stmt.step()
            }
            deleted
        }

    override suspend fun getBetLines(
        periodId: Long,
        betType: BetType?,
        customerFilter: String?,
        numberFilter: String?,
    ): List<BetLine> = factory.withReadConnection { conn ->
        val sql = StringBuilder(
            """
            SELECT l.id, l.period_id, l.slip_id, l.customer_id, c.name, l.bet_type, l.number_text, l.amount_scaled, l.created_at
            FROM bet_lines l
            INNER JOIN customers c ON c.id = l.customer_id
            WHERE l.period_id = ?
            """.trimIndent(),
        )
        val args = mutableListOf<Any>(periodId)
        if (betType != null) {
            sql.append(" AND l.bet_type = ?")
            args.add(betType.dbCode)
        }
        if (!customerFilter.isNullOrBlank()) {
            sql.append(" AND c.name LIKE ?")
            args.add("%${customerFilter.trim()}%")
        }
        if (!numberFilter.isNullOrBlank()) {
            sql.append(" AND l.number_text LIKE ?")
            args.add("%${numberFilter.trim()}%")
        }
        sql.append(" ORDER BY l.id DESC;")

        conn.prepare(sql.toString()).use { stmt ->
            args.forEachIndexed { idx, v ->
                when (v) {
                    is Long -> stmt.bindLong(idx + 1, v)
                    is String -> stmt.bindText(idx + 1, v)
                }
            }
            buildList {
                while (stmt.step()) {
                    add(
                        BetLine(
                            id = stmt.getLong(0),
                            periodId = stmt.getLong(1),
                            slipId = stmt.getLong(2),
                            customerId = stmt.getLong(3),
                            customerName = stmt.getText(4),
                            betType = BetType.parseDbCode(stmt.getText(5)),
                            numberText = stmt.getText(6),
                            amount = MoneyScale.fromScaled(stmt.getLong(7)),
                            createdAt = stmt.getText(8),
                        ),
                    )
                }
            }
        }
    }

    override suspend fun getRecentSlips(periodId: Long, limit: Int): List<BetSlip> =
        factory.withReadConnection { conn ->
            conn.prepare(
                """
                SELECT s.id, s.period_id, s.customer_id, c.name, s.entry_mode, s.raw_input, s.created_at
                FROM bet_slips s
                INNER JOIN customers c ON c.id = s.customer_id
                WHERE s.period_id = ?
                ORDER BY s.id DESC
                LIMIT ?;
                """.trimIndent(),
            ).use { stmt ->
                stmt.bindLong(1, periodId)
                stmt.bindLong(2, limit.toLong())
                buildList {
                    while (stmt.step()) {
                        add(
                            BetSlip(
                                id = stmt.getLong(0),
                                periodId = stmt.getLong(1),
                                customerId = stmt.getLong(2),
                                customerName = stmt.getText(3),
                                entryMode = EntryMode.parseDbCode(stmt.getText(4)),
                                rawInput = stmt.getText(5),
                                createdAt = stmt.getText(6),
                            ),
                        )
                    }
                }
            }
        }

    override suspend fun deleteLastSlip(periodId: Long): Int =
        factory.runInImmediateTransaction { conn ->
            val slipId = conn.prepare(
                "SELECT id FROM bet_slips WHERE period_id = ? ORDER BY id DESC LIMIT 1;",
            ).use { stmt ->
                stmt.bindLong(1, periodId)
                if (stmt.step()) stmt.getLong(0) else null
            } ?: return@runInImmediateTransaction 0

            val lineCount = conn.prepare("SELECT COUNT(*) FROM bet_lines WHERE slip_id = ?;").use { stmt ->
                stmt.bindLong(1, slipId)
                if (stmt.step()) stmt.getLong(0).toInt() else 0
            }
            conn.prepare("DELETE FROM bet_slips WHERE id = ? AND period_id = ?;").use { stmt ->
                stmt.bindLong(1, slipId)
                stmt.bindLong(2, periodId)
                stmt.step()
            }
            lineCount
        }

    override suspend fun deleteSlip(periodId: Long, slipId: Long): Int =
        factory.runInImmediateTransaction { conn ->
            val lineCount = conn.prepare(
                "SELECT COUNT(*) FROM bet_lines WHERE slip_id = ? AND period_id = ?;",
            ).use { stmt ->
                stmt.bindLong(1, slipId)
                stmt.bindLong(2, periodId)
                if (stmt.step()) stmt.getLong(0).toInt() else 0
            }
            conn.prepare("DELETE FROM bet_slips WHERE id = ? AND period_id = ?;").use { stmt ->
                stmt.bindLong(1, slipId)
                stmt.bindLong(2, periodId)
                stmt.step()
            }
            lineCount
        }

    override suspend fun deleteBetLines(periodId: Long, lineIds: List<Long>): DeleteResult {
        val uniqueIds = lineIds.distinct()
        if (uniqueIds.isEmpty()) return DeleteResult(0, BigDecimal.ZERO)

        return factory.runInImmediateTransaction { conn ->
            var totalRows = 0
            var totalScaled = 0L

            // Chunk IN (...) clauses to stay well below SQLite variable limits
            for (chunk in uniqueIds.chunked(500)) {
                val placeholders = chunk.joinToString(",") { "?" }
                conn.prepare(
                    "SELECT COUNT(*), CAST(COALESCE(SUM(amount_scaled), 0) AS INTEGER) FROM bet_lines WHERE period_id = ? AND id IN ($placeholders);",
                ).use { stmt ->
                    stmt.bindLong(1, periodId)
                    chunk.forEachIndexed { idx, id -> stmt.bindLong(idx + 2, id) }
                    if (stmt.step()) {
                        totalRows += stmt.getLong(0).toInt()
                        totalScaled += stmt.getLong(1)
                    }
                }
                conn.prepare("DELETE FROM bet_lines WHERE period_id = ? AND id IN ($placeholders);").use { stmt ->
                    stmt.bindLong(1, periodId)
                    chunk.forEachIndexed { idx, id -> stmt.bindLong(idx + 2, id) }
                    stmt.step()
                }
            }

            // Cleanup orphan slips
            conn.prepare(
                "DELETE FROM bet_slips WHERE period_id = ? AND NOT EXISTS (SELECT 1 FROM bet_lines WHERE slip_id = bet_slips.id);",
            ).use { stmt ->
                stmt.bindLong(1, periodId)
                stmt.step()
            }

            val deletedAmount = MoneyScale.fromScaled(totalScaled)
            insertAudit(conn, periodId, "DELETE_SELECTED_LINES", "{\"rows\":$totalRows,\"amount\":\"$deletedAmount\"}")
            DeleteResult(totalRows, deletedAmount)
        }
    }

    override suspend fun clearBets(periodId: Long, betType: BetType?): DeleteResult =
        factory.runInImmediateTransaction { conn ->
            val sqlCount = if (betType == null) {
                "SELECT COUNT(*), CAST(COALESCE(SUM(amount_scaled), 0) AS INTEGER) FROM bet_lines WHERE period_id = ?;"
            } else {
                "SELECT COUNT(*), CAST(COALESCE(SUM(amount_scaled), 0) AS INTEGER) FROM bet_lines WHERE period_id = ? AND bet_type = ?;"
            }
            var rows = 0
            var scaled = 0L
            conn.prepare(sqlCount).use { stmt ->
                stmt.bindLong(1, periodId)
                if (betType != null) stmt.bindText(2, betType.dbCode)
                if (stmt.step()) {
                    rows = stmt.getLong(0).toInt()
                    scaled = stmt.getLong(1)
                }
            }
            if (betType == null) {
                conn.prepare("DELETE FROM bet_lines WHERE period_id = ?;").use { stmt ->
                    stmt.bindLong(1, periodId)
                    stmt.step()
                }
                conn.prepare("DELETE FROM bet_slips WHERE period_id = ?;").use { stmt ->
                    stmt.bindLong(1, periodId)
                    stmt.step()
                }
            } else {
                conn.prepare("DELETE FROM bet_lines WHERE period_id = ? AND bet_type = ?;").use { stmt ->
                    stmt.bindLong(1, periodId)
                    stmt.bindText(2, betType.dbCode)
                    stmt.step()
                }
                conn.prepare(
                    "DELETE FROM bet_slips WHERE period_id = ? AND NOT EXISTS (SELECT 1 FROM bet_lines WHERE slip_id = bet_slips.id);",
                ).use { stmt ->
                    stmt.bindLong(1, periodId)
                    stmt.step()
                }
            }
            val amount = MoneyScale.fromScaled(scaled)
            insertAudit(conn, periodId, "CLEAR_BETS", "{\"betType\":\"${betType?.dbCode ?: "ALL"}\",\"rows\":$rows,\"amount\":\"$amount\"}")
            DeleteResult(rows, amount)
        }

    override suspend fun getBetTotals(periodId: Long, betType: BetType?): BetTotals =
        factory.withReadConnection { conn ->
            val sql = if (betType == null) {
                "SELECT COUNT(*), CAST(COALESCE(SUM(amount_scaled), 0) AS INTEGER) FROM bet_lines WHERE period_id = ?;"
            } else {
                "SELECT COUNT(*), CAST(COALESCE(SUM(amount_scaled), 0) AS INTEGER) FROM bet_lines WHERE period_id = ? AND bet_type = ?;"
            }
            conn.prepare(sql).use { stmt ->
                stmt.bindLong(1, periodId)
                if (betType != null) stmt.bindText(2, betType.dbCode)
                if (stmt.step()) {
                    BetTotals(stmt.getLong(0).toInt(), MoneyScale.fromScaled(stmt.getLong(1)))
                } else {
                    BetTotals(0, BigDecimal.ZERO)
                }
            }
        }

    override suspend fun getNumberAggregates(periodId: Long, betType: BetType): List<NumberAggregate> =
        factory.withReadConnection { conn ->
            conn.prepare(
                """
                SELECT number_text, CAST(COALESCE(SUM(amount_scaled), 0) AS INTEGER) AS total_scaled
                FROM bet_lines
                WHERE period_id = ? AND bet_type = ?
                GROUP BY number_text
                ORDER BY number_text ASC;
                """.trimIndent(),
            ).use { stmt ->
                stmt.bindLong(1, periodId)
                stmt.bindText(2, betType.dbCode)
                buildList {
                    while (stmt.step()) {
                        add(NumberAggregate(stmt.getText(0), MoneyScale.fromScaled(stmt.getLong(1))))
                    }
                }
            }
        }

    override suspend fun getToadAdjustmentTotal(periodId: Long): BigDecimal =
        factory.withReadConnection { conn ->
            conn.prepare(
                "SELECT CAST(COALESCE(SUM(amount_scaled), 0) AS INTEGER) FROM bet_lines WHERE period_id = ? AND bet_type = 'THREE_TOAD_ADJ';",
            ).use { stmt ->
                stmt.bindLong(1, periodId)
                if (stmt.step()) MoneyScale.fromScaled(stmt.getLong(0)) else BigDecimal.ZERO
            }
        }

    override suspend fun getRiskCutConfig(periodId: Long, betType: BetType): RiskCutConfig? =
        factory.withReadConnection { conn ->
            conn.prepare(
                "SELECT rank_value, selected_formula, updated_at FROM risk_cut_configs WHERE period_id = ? AND bet_type = ?;",
            ).use { stmt ->
                stmt.bindLong(1, periodId)
                stmt.bindText(2, betType.dbCode)
                if (stmt.step()) {
                    RiskCutConfig(
                        periodId = periodId,
                        betType = betType,
                        rankValue = stmt.getLong(0).toInt(),
                        selectedFormula = RiskFormula.fromInt(stmt.getLong(1).toInt()),
                        updatedAt = stmt.getText(2),
                    )
                } else {
                    null
                }
            }
        }

    override suspend fun saveRiskCutConfig(periodId: Long, betType: BetType, rankValue: Int, selectedFormula: RiskFormula) {
        factory.runInImmediateTransaction { conn ->
            conn.prepare(
                """
                INSERT INTO risk_cut_configs (period_id, bet_type, rank_value, selected_formula, updated_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(period_id, bet_type) DO UPDATE SET
                    rank_value = excluded.rank_value,
                    selected_formula = excluded.selected_formula,
                    updated_at = excluded.updated_at;
                """.trimIndent(),
            ).use { stmt ->
                stmt.bindLong(1, periodId)
                stmt.bindText(2, betType.dbCode)
                stmt.bindLong(3, rankValue.toLong())
                stmt.bindLong(4, selectedFormula.value.toLong())
                stmt.bindText(5, nowIso())
                stmt.step()
            }
        }
    }

    override suspend fun getDrawResults(periodId: Long): DrawResults =
        factory.withReadConnection { conn ->
            val map = HashMap<String, String>()
            conn.prepare("SELECT slot_code, number_text FROM draw_results WHERE period_id = ?;").use { stmt ->
                stmt.bindLong(1, periodId)
                while (stmt.step()) {
                    map[stmt.getText(0)] = stmt.getText(1)
                }
            }
            DrawResults(
                twoUp = map["TWO_UP"],
                twoDown = map["TWO_DOWN"],
                threeUp = map["THREE_UP"],
                threeDown1 = map["THREE_DOWN_1"],
                threeDown2 = map["THREE_DOWN_2"],
                threeDown3 = map["THREE_DOWN_3"],
                threeDown4 = map["THREE_DOWN_4"],
                runTwo1 = map["RUN_TWO_1"],
                runTwo2 = map["RUN_TWO_2"],
                runThree1 = map["RUN_THREE_1"],
                runThree2 = map["RUN_THREE_2"],
                runThree3 = map["RUN_THREE_3"],
            )
        }

    override suspend fun saveDrawResults(periodId: Long, results: DrawResults) {
        factory.runInImmediateTransaction { conn ->
            conn.prepare(
                """
                INSERT INTO draw_results (period_id, slot_code, number_text)
                VALUES (?, ?, ?)
                ON CONFLICT(period_id, slot_code) DO UPDATE SET number_text = excluded.number_text;
                """.trimIndent(),
            ).use { stmt ->
                for ((slot, num) in results.toSlotPairs()) {
                    stmt.reset()
                    stmt.bindLong(1, periodId)
                    stmt.bindText(2, slot)
                    stmt.bindText(3, num)
                    stmt.step()
                }
            }
        }
    }

    override suspend fun getCustomers(): List<Customer> =
        factory.withReadConnection { conn ->
            conn.prepare("SELECT id, name, note, created_at FROM customers ORDER BY name COLLATE NOCASE ASC;").use { stmt ->
                buildList {
                    while (stmt.step()) {
                        add(Customer(stmt.getLong(0), stmt.getText(1), stmt.getText(2), stmt.getText(3)))
                    }
                }
            }
        }

    override suspend fun logAudit(periodId: Long?, action: String, detailJson: String) {
        factory.runInImmediateTransaction { conn ->
            insertAudit(conn, periodId, action, detailJson)
        }
    }

    override suspend fun getAuditLogs(periodId: Long?, limit: Int): List<AuditLogEntry> =
        factory.withReadConnection { conn ->
            val sql = if (periodId == null) {
                "SELECT id, period_id, action, detail_json, created_at FROM audit_logs ORDER BY id DESC LIMIT ?;"
            } else {
                "SELECT id, period_id, action, detail_json, created_at FROM audit_logs WHERE period_id = ? ORDER BY id DESC LIMIT ?;"
            }
            conn.prepare(sql).use { stmt ->
                if (periodId == null) {
                    stmt.bindLong(1, limit.toLong())
                } else {
                    stmt.bindLong(1, periodId)
                    stmt.bindLong(2, limit.toLong())
                }
                buildList {
                    while (stmt.step()) {
                        add(
                            AuditLogEntry(
                                id = stmt.getLong(0),
                                periodId = if (stmt.isNull(1)) null else stmt.getLong(1),
                                action = stmt.getText(2),
                                detailJson = stmt.getText(3),
                                createdAt = stmt.getText(4),
                            ),
                        )
                    }
                }
            }
        }

    override fun getDatabasePath(): String = factory.databaseFile.absolutePath

    override suspend fun closeConnections() {
        // Each operation opens and closes its own bundled connection cleanly.
    }

    private fun getOrCreateCustomerId(conn: SQLiteConnection, name: String, now: String): Long {
        val clean = name.trim()
        conn.prepare("SELECT id FROM customers WHERE name = ? COLLATE NOCASE LIMIT 1;").use { stmt ->
            stmt.bindText(1, clean)
            if (stmt.step()) return stmt.getLong(0)
        }
        conn.prepare("INSERT INTO customers (name, note, created_at) VALUES (?, '', ?);").use { stmt ->
            stmt.bindText(1, clean)
            stmt.bindText(2, now)
            stmt.step()
        }
        return lastInsertRowId(conn)
    }

    private fun insertSlip(
        conn: SQLiteConnection,
        periodId: Long,
        customerId: Long,
        mode: EntryMode,
        rawInput: String,
        now: String,
    ): Long {
        conn.prepare(
            "INSERT INTO bet_slips (period_id, customer_id, entry_mode, raw_input, created_at) VALUES (?, ?, ?, ?, ?);",
        ).use { stmt ->
            stmt.bindLong(1, periodId)
            stmt.bindLong(2, customerId)
            stmt.bindText(3, mode.dbCode)
            stmt.bindText(4, rawInput)
            stmt.bindText(5, now)
            stmt.step()
        }
        return lastInsertRowId(conn)
    }

    private fun insertLines(
        conn: SQLiteConnection,
        periodId: Long,
        slipId: Long,
        customerId: Long,
        lines: List<BetLineDraft>,
        now: String,
    ) {
        conn.prepare(
            """
            INSERT INTO bet_lines (period_id, slip_id, customer_id, bet_type, number_text, amount_scaled, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?);
            """.trimIndent(),
        ).use { stmt ->
            for (line in lines) {
                stmt.reset()
                stmt.bindLong(1, periodId)
                stmt.bindLong(2, slipId)
                stmt.bindLong(3, customerId)
                stmt.bindText(4, line.betType.dbCode)
                stmt.bindText(5, line.numberText)
                stmt.bindLong(6, MoneyScale.toScaled(line.amount))
                stmt.bindText(7, now)
                stmt.step()
            }
        }
    }

    private fun insertAudit(conn: SQLiteConnection, periodId: Long?, action: String, detailJson: String) {
        conn.prepare("INSERT INTO audit_logs (period_id, action, detail_json, created_at) VALUES (?, ?, ?, ?);").use { stmt ->
            if (periodId == null) stmt.bindNull(1) else stmt.bindLong(1, periodId)
            stmt.bindText(2, action)
            stmt.bindText(3, detailJson)
            stmt.bindText(4, nowIso())
            stmt.step()
        }
    }

    private fun lastInsertRowId(conn: SQLiteConnection): Long =
        conn.prepare("SELECT last_insert_rowid();").use { stmt ->
            if (stmt.step()) stmt.getLong(0) else 0L
        }
}
