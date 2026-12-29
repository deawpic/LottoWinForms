package com.lotto.data.backup

import android.content.Context
import androidx.sqlite.execSQL
import com.lotto.data.db.SchemaMigrator
import com.lotto.data.db.SqliteConnectionFactory
import com.lotto.domain.repository.BackupService
import com.lotto.domain.repository.LottoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Safe SQLite VACUUM INTO backup & validated SAF restore with automatic pre_restore snapshot.
 */
class SafBackupService(
    private val context: Context,
    private val factory: SqliteConnectionFactory,
    private val repository: LottoRepository,
) : BackupService {

    private val backupDir: File = File(context.filesDir, "backups").apply { mkdirs() }
    private val stampFmt = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
    private val displayFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    @Volatile
    private var lastBackupText: String? = null

    override suspend fun createInternalBackup(reasonTag: String): String =
        factory.withExclusiveLock {
            val safeTag = reasonTag.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val target = File(backupDir, "lotto_backup_${safeTag}_${LocalDateTime.now().format(stampFmt)}.db")
            if (target.exists()) target.delete()

            val escaped = target.absolutePath.replace("'", "''")
            val conn = factory.openConnection()
            try {
                conn.execSQL("VACUUM INTO '$escaped';")
            } finally {
                conn.close()
            }
            lastBackupText = LocalDateTime.now().format(displayFmt)
            target.absolutePath
        }

    override suspend fun exportBackupToStream(reasonTag: String, outputStream: OutputStream): String {
        val tempFile = File(context.cacheDir, "export_${System.currentTimeMillis()}.db")
        try {
            factory.withExclusiveLock {
                if (tempFile.exists()) tempFile.delete()
                val escaped = tempFile.absolutePath.replace("'", "''")
                val conn = factory.openConnection()
                try {
                    conn.execSQL("VACUUM INTO '$escaped';")
                } finally {
                    conn.close()
                }
            }
            withContext(Dispatchers.IO) {
                tempFile.inputStream().use { input ->
                    outputStream.use { out ->
                        input.copyTo(out)
                        out.flush()
                    }
                }
            }
            val nowText = LocalDateTime.now().format(displayFmt)
            lastBackupText = nowText
            return "lotto_backup_${reasonTag}_${LocalDateTime.now().format(stampFmt)}.db"
        } finally {
            tempFile.delete()
        }
    }

    override suspend fun restoreBackupFromStream(inputStream: InputStream): String {
        val candidate = File(context.cacheDir, "restore_candidate_${System.currentTimeMillis()}.db")
        try {
            // 1. Copy SAF stream into private cache with size guard (250 MB max)
            withContext(Dispatchers.IO) {
                var total = 0L
                val maxBytes = 250L * 1024L * 1024L
                val buf = ByteArray(8192)
                candidate.outputStream().use { out ->
                    inputStream.use { input ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) {
                                throw IllegalArgumentException("ไฟล์สำรองมีขนาดใหญ่เกินกำหนด (>250 MB)")
                            }
                            out.write(buf, 0, read)
                        }
                    }
                }
                if (total == 0L) {
                    throw IllegalArgumentException("ไฟล์สำรองว่างเปล่า")
                }
            }

            // 2. Validate candidate read-only (PRAGMA integrity_check + draw_periods table)
            factory.withReadOnlyFile(candidate.absolutePath) { conn ->
                val check = conn.prepare("PRAGMA integrity_check;").use { stmt ->
                    if (stmt.step()) stmt.getText(0) else ""
                }
                if (!check.equals("ok", ignoreCase = true)) {
                    throw IllegalStateException("ไฟล์สำรองเสียหาย (integrity_check: $check)")
                }
                val hasPeriods = conn.prepare(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name='draw_periods';",
                ).use { stmt -> stmt.step() }
                if (!hasPeriods) {
                    throw IllegalStateException("ไฟล์ที่เลือกไม่ใช่ฐานข้อมูล LottoManager (ไม่พบตาราง draw_periods)")
                }
            }

            // 3. Auto-create safety pre_restore backup
            val preRestorePath = if (factory.databaseFile.exists() && factory.databaseFile.length() > 0L) {
                createInternalBackup("pre_restore")
            } else {
                ""
            }

            // 4. Atomic swap inside exclusive lock
            factory.withExclusiveLock {
                factory.deleteWalSidecars()
                val staged = File("${factory.databaseFile.absolutePath}.restore_tmp")
                candidate.copyTo(staged, overwrite = true)
                if (!staged.renameTo(factory.databaseFile)) {
                    staged.copyTo(factory.databaseFile, overwrite = true)
                    staged.delete()
                }
                factory.deleteWalSidecars()
            }

            // 5. Ensure migrations & audit log
            SchemaMigrator.migrate(factory)
            repository.logAudit(null, "RESTORE_BACKUP", "{\"preRestore\":\"${File(preRestorePath).name}\"}")
            return preRestorePath
        } finally {
            candidate.delete()
        }
    }

    override suspend fun listBackups(): List<String> = withContext(Dispatchers.IO) {
        backupDir.listFiles { f -> f.isFile && f.extension.equals("db", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { it.absolutePath }
            ?: emptyList()
    }

    override fun getLastBackupTimeText(): String? = lastBackupText
}
