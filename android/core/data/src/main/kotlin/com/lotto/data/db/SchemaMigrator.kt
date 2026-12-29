package com.lotto.data.db

import androidx.sqlite.execSQL

/**
 * Forward-only SQLite STRICT schema migrations tracked by PRAGMA user_version.
 * Exact binary parity with WinForms src/Lotto.Infrastructure/Persistence/SchemaMigrator.cs (v1).
 */
object SchemaMigrator {
    const val CURRENT_VERSION: Int = 1

    private val MIGRATION_001_STATEMENTS: List<String> = listOf(
        """
        CREATE TABLE IF NOT EXISTS draw_periods (
            id          INTEGER PRIMARY KEY AUTOINCREMENT,
            period_code TEXT    NOT NULL UNIQUE,
            title       TEXT    NOT NULL,
            status      TEXT    NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'SETTLED', 'ARCHIVED')),
            created_at  TEXT    NOT NULL,
            updated_at  TEXT    NOT NULL
        ) STRICT;
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS payout_rates (
            period_id   INTEGER NOT NULL,
            bet_type    TEXT    NOT NULL CHECK (bet_type IN (
                            'TWO_UP', 'TWO_DOWN', 'THREE_UP', 'THREE_DOWN',
                            'RUN_TWO', 'RUN_THREE', 'THREE_TOAD')),
            base_rate   INTEGER NOT NULL CHECK (base_rate >= 0),
            updated_at  TEXT    NOT NULL,
            PRIMARY KEY (period_id, bet_type),
            FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE CASCADE
        ) STRICT;
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS number_limits (
            period_id       INTEGER NOT NULL,
            digit_length    INTEGER NOT NULL CHECK (digit_length IN (2, 3)),
            number_text     TEXT    NOT NULL,
            multiplier_bps  INTEGER NOT NULL CHECK (multiplier_bps BETWEEN 0 AND 10000),
            PRIMARY KEY (period_id, digit_length, number_text),
            FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE CASCADE
        ) STRICT;
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS customers (
            id          INTEGER PRIMARY KEY AUTOINCREMENT,
            name        TEXT    NOT NULL UNIQUE COLLATE NOCASE,
            note        TEXT    NOT NULL DEFAULT '',
            created_at  TEXT    NOT NULL
        ) STRICT;
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS bet_slips (
            id           INTEGER PRIMARY KEY AUTOINCREMENT,
            period_id    INTEGER NOT NULL,
            customer_id  INTEGER NOT NULL,
            entry_mode   TEXT    NOT NULL CHECK (entry_mode IN (
                             'TWO_DIRECT', 'THREE_DIRECT_TOAD', 'THREE_PERM', 'RUN', 'DOOR_19', 'IMPORT_XLSM')),
            raw_input    TEXT    NOT NULL,
            created_at   TEXT    NOT NULL,
            FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE CASCADE,
            FOREIGN KEY (customer_id) REFERENCES customers(id) ON DELETE RESTRICT
        ) STRICT;
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS bet_lines (
            id                  INTEGER PRIMARY KEY AUTOINCREMENT,
            period_id           INTEGER NOT NULL,
            slip_id             INTEGER NOT NULL,
            customer_id         INTEGER NOT NULL,
            bet_type            TEXT    NOT NULL CHECK (bet_type IN (
                                    'TWO_UP', 'TWO_DOWN', 'THREE_UP', 'THREE_DOWN',
                                    'RUN_TWO', 'RUN_THREE', 'THREE_TOAD_ADJ')),
            number_text         TEXT    NOT NULL,
            amount_scaled       INTEGER NOT NULL,
            created_at          TEXT    NOT NULL,
            FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE CASCADE,
            FOREIGN KEY (slip_id) REFERENCES bet_slips(id) ON DELETE CASCADE,
            FOREIGN KEY (customer_id) REFERENCES customers(id) ON DELETE RESTRICT
        ) STRICT;
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS risk_cut_configs (
            period_id        INTEGER NOT NULL,
            bet_type         TEXT    NOT NULL CHECK (bet_type IN (
                                 'TWO_UP', 'TWO_DOWN', 'THREE_UP', 'THREE_DOWN',
                                 'RUN_TWO', 'RUN_THREE')),
            rank_value       INTEGER NOT NULL CHECK (rank_value >= 1),
            selected_formula INTEGER NOT NULL DEFAULT 1 CHECK (selected_formula IN (1, 2, 3)),
            updated_at       TEXT    NOT NULL,
            PRIMARY KEY (period_id, bet_type),
            FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE CASCADE
        ) STRICT;
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS draw_results (
            period_id   INTEGER NOT NULL,
            slot_code   TEXT    NOT NULL CHECK (slot_code IN (
                            'TWO_UP', 'TWO_DOWN', 'THREE_UP',
                            'THREE_DOWN_1', 'THREE_DOWN_2', 'THREE_DOWN_3', 'THREE_DOWN_4',
                            'RUN_TWO_1', 'RUN_TWO_2',
                            'RUN_THREE_1', 'RUN_THREE_2', 'RUN_THREE_3')),
            number_text TEXT    NOT NULL,
            PRIMARY KEY (period_id, slot_code),
            FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE CASCADE
        ) STRICT;
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS audit_logs (
            id          INTEGER PRIMARY KEY AUTOINCREMENT,
            period_id   INTEGER,
            action      TEXT    NOT NULL,
            detail_json TEXT    NOT NULL,
            created_at  TEXT    NOT NULL,
            FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE SET NULL
        ) STRICT;
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_bet_lines_period_type_num ON bet_lines(period_id, bet_type, number_text);",
        "CREATE INDEX IF NOT EXISTS idx_bet_lines_period_customer ON bet_lines(period_id, customer_id, bet_type);",
        "CREATE INDEX IF NOT EXISTS idx_bet_slips_period_created ON bet_slips(period_id, id DESC);",
        "CREATE INDEX IF NOT EXISTS idx_bet_lines_slip_id ON bet_lines(slip_id);",
    )

    suspend fun migrate(factory: SqliteConnectionFactory) {
        factory.runInImmediateTransaction { conn ->
            val version = conn.prepare("PRAGMA user_version;").use { stmt ->
                if (stmt.step()) stmt.getLong(0).toInt() else 0
            }
            if (version < 1) {
                for (ddl in MIGRATION_001_STATEMENTS) {
                    conn.execSQL(ddl)
                }
                conn.execSQL("PRAGMA user_version = $CURRENT_VERSION;")
            }
        }
    }
}
