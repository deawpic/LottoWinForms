using Lotto.Application.Interfaces;
using Lotto.Infrastructure.Persistence;
using Microsoft.Data.Sqlite;

namespace Lotto.Infrastructure.Backup;

/// <summary>
/// Creates consistent live SQLite backups using VACUUM INTO (never raw file copy under WAL).
/// </summary>
public sealed class SqliteBackupService : IBackupService
{
    private readonly SqliteConnectionFactory _factory;
    public string BackupDirectory { get; }

    public SqliteBackupService(SqliteConnectionFactory factory)
    {
        _factory = factory;
        var dbDir = Path.GetDirectoryName(factory.DatabasePath) ?? ".";
        BackupDirectory = Path.Combine(dbDir, "backups");
        Directory.CreateDirectory(BackupDirectory);
    }

    public Task<string> CreateBackupAsync(string reasonTag = "manual", CancellationToken ct = default) =>
        CreateBackupToDirectoryAsync(reasonTag, BackupDirectory, ct);

    public async Task<string> CreateBackupToDirectoryAsync(string reasonTag, string targetDirectory, CancellationToken ct = default)
    {
        if (string.IsNullOrWhiteSpace(targetDirectory))
            targetDirectory = BackupDirectory;

        Directory.CreateDirectory(targetDirectory);
        var safeTag = new string(reasonTag.Where(c => char.IsLetterOrDigit(c) || c == '_' || c == '-').ToArray());
        if (string.IsNullOrEmpty(safeTag)) safeTag = "backup";

        var fileName = $"lotto_{DateTime.Now:yyyyMMdd_HHmmss}_{safeTag}.db";
        var targetPath = Path.Combine(targetDirectory, fileName);
        if (File.Exists(targetPath))
            File.Delete(targetPath);

        // Escape single quotes for SQLite string literal in VACUUM INTO
        var escaped = targetPath.Replace("'", "''");
        await using var conn = await _factory.OpenAsync(ct);
        await using var cmd = conn.CreateCommand();
        cmd.CommandText = $"VACUUM INTO '{escaped}';";
        await cmd.ExecuteNonQueryAsync(ct);

        return targetPath;
    }

    public async Task<string> RestoreBackupAsync(string backupFilePath, CancellationToken ct = default)
    {
        if (string.IsNullOrWhiteSpace(backupFilePath) || !File.Exists(backupFilePath))
            throw new FileNotFoundException("ไม่พบไฟล์สำรองข้อมูลที่เลือก", backupFilePath);

        string fullBackupPath = Path.GetFullPath(backupFilePath);
        string fullDbPath = Path.GetFullPath(_factory.DatabasePath);
        if (string.Equals(fullBackupPath, fullDbPath, StringComparison.OrdinalIgnoreCase))
            throw new InvalidOperationException("ไม่สามารถกู้คืนทับจากไฟล์ฐานข้อมูลที่ใช้งานอยู่ได้");

        // 1. Validate candidate backup file (read-only integrity & schema check)
        var verifyBuilder = new SqliteConnectionStringBuilder
        {
            DataSource = fullBackupPath,
            Mode = SqliteOpenMode.ReadOnly,
            Pooling = false
        };

        await using (var checkConn = new SqliteConnection(verifyBuilder.ToString()))
        {
            await checkConn.OpenAsync(ct);

            await using (var integrityCmd = checkConn.CreateCommand())
            {
                integrityCmd.CommandText = "PRAGMA integrity_check;";
                var integrityResult = (await integrityCmd.ExecuteScalarAsync(ct))?.ToString();
                if (!string.Equals(integrityResult, "ok", StringComparison.OrdinalIgnoreCase))
                    throw new InvalidDataException($"ไฟล์สำรองข้อมูลไม่สมบูรณ์ (integrity_check: {integrityResult})");
            }

            await using (var tableCmd = checkConn.CreateCommand())
            {
                tableCmd.CommandText = "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'draw_periods';";
                long count = Convert.ToInt64(await tableCmd.ExecuteScalarAsync(ct));
                if (count == 0)
                    throw new InvalidDataException("ไฟล์ที่เลือกไม่ใช่ฐานข้อมูล Lotto Manager (ไม่พบตาราง draw_periods)");
            }
        }

        // 2. Always auto-backup current database before replacing
        string safetyBackupPath = await CreateBackupAsync("pre_restore", ct);

        // 3. Stage copy and atomically replace live database
        SqliteConnection.ClearAllPools();
        string tempStagePath = fullDbPath + ".restore_tmp";
        try
        {
            File.Copy(fullBackupPath, tempStagePath, overwrite: true);

            foreach (var sidecar in new[] { fullDbPath + "-wal", fullDbPath + "-shm" })
            {
                if (File.Exists(sidecar))
                    File.Delete(sidecar);
            }

            File.Move(tempStagePath, fullDbPath, overwrite: true);
        }
        catch
        {
            if (File.Exists(tempStagePath))
            {
                try { File.Delete(tempStagePath); } catch { /* ignore cleanup error */ }
            }
            throw;
        }

        return safetyBackupPath;
    }

    public Task<IReadOnlyList<string>> ListBackupsAsync(CancellationToken ct = default)
    {
        if (!Directory.Exists(BackupDirectory))
            return Task.FromResult<IReadOnlyList<string>>([]);

        IReadOnlyList<string> files = Directory.EnumerateFiles(BackupDirectory, "lotto_*.db")
            .OrderByDescending(static p => p, StringComparer.OrdinalIgnoreCase)
            .ToList();

        return Task.FromResult(files);
    }

    public string? GetLastBackupTimeText()
    {
        if (!Directory.Exists(BackupDirectory)) return null;
        var latest = new DirectoryInfo(BackupDirectory)
            .EnumerateFiles("lotto_*.db")
            .OrderByDescending(static f => f.LastWriteTime)
            .FirstOrDefault();

        return latest?.LastWriteTime.ToString("HH:mm (dd/MM)");
    }
}
