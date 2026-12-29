package com.lotto.data.db

import android.content.Context
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Opens bundled SQLite connections (supporting STRICT tables & VACUUM INTO on minSdk 26+)
 * with strict durability PRAGMAs matching WinForms SqliteConnectionFactory.
 */
class SqliteConnectionFactory(
    context: Context,
    fileName: String = "lotto.db",
) {
    val databaseFile: File = File(context.filesDir, fileName)
    private val driver = BundledSQLiteDriver()
    private val writeMutex = Mutex()
    private var activeConnections: MutableSet<SQLiteConnection> = mutableSetOf()

    init {
        databaseFile.parentFile?.mkdirs()
    }

    fun openConnection(path: String = databaseFile.absolutePath, applyDurabilityPragmas: Boolean = true): SQLiteConnection {
        val conn = driver.open(path)
        if (applyDurabilityPragmas) {
            conn.execSQL("PRAGMA foreign_keys = ON;")
            conn.execSQL("PRAGMA journal_mode = WAL;")
            conn.execSQL("PRAGMA synchronous = FULL;")
            conn.execSQL("PRAGMA busy_timeout = 5000;")
        }
        return conn
    }

    suspend fun <T> withReadConnection(block: (SQLiteConnection) -> T): T =
        withContext(Dispatchers.IO) {
            val conn = openConnection()
            try {
                block(conn)
            } finally {
                conn.close()
            }
        }

    suspend fun <T> withReadOnlyFile(path: String, block: (SQLiteConnection) -> T): T =
        withContext(Dispatchers.IO) {
            val conn = driver.open(path)
            try {
                conn.execSQL("PRAGMA busy_timeout = 5000;")
                conn.execSQL("PRAGMA query_only = ON;")
                block(conn)
            } finally {
                conn.close()
            }
        }

    suspend fun <T> runInImmediateTransaction(block: (SQLiteConnection) -> T): T =
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                val conn = openConnection()
                try {
                    conn.execSQL("BEGIN IMMEDIATE;")
                    val result = block(conn)
                    conn.execSQL("COMMIT;")
                    result
                } catch (e: Exception) {
                    runCatching { conn.execSQL("ROLLBACK;") }
                    throw e
                } finally {
                    conn.close()
                }
            }
        }

    suspend fun <T> withExclusiveLock(block: () -> T): T =
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                block()
            }
        }

    fun deleteWalSidecars() {
        File("${databaseFile.absolutePath}-wal").delete()
        File("${databaseFile.absolutePath}-shm").delete()
    }
}
