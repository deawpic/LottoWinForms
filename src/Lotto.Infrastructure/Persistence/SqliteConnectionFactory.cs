using Microsoft.Data.Sqlite;

namespace Lotto.Infrastructure.Persistence;

/// <summary>
/// Opens SQLite connections on local disk with mandatory safety PRAGMAs on EVERY open.
/// </summary>
public sealed class SqliteConnectionFactory
{
    public string DatabasePath { get; }
    private readonly string _connectionString;

    public SqliteConnectionFactory(string? customPath = null)
    {
        DatabasePath = string.IsNullOrWhiteSpace(customPath)
            ? GetDefaultDatabasePath()
            : Path.GetFullPath(customPath);

        var dir = Path.GetDirectoryName(DatabasePath);
        if (!string.IsNullOrWhiteSpace(dir))
            Directory.CreateDirectory(dir);

        var builder = new SqliteConnectionStringBuilder
        {
            DataSource = DatabasePath,
            Mode = SqliteOpenMode.ReadWriteCreate,
            Cache = SqliteCacheMode.Shared,
            Pooling = false
        };
        _connectionString = builder.ToString();
    }

    public static string GetDefaultDatabasePath()
    {
        var appData = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        return Path.Combine(appData, "LottoWinForms", "lotto.db");
    }

    public async Task<SqliteConnection> OpenAsync(CancellationToken ct = default)
    {
        var conn = new SqliteConnection(_connectionString);
        await conn.OpenAsync(ct);

        await using var cmd = conn.CreateCommand();
        cmd.CommandText = """
            PRAGMA foreign_keys = ON;
            PRAGMA journal_mode = WAL;
            PRAGMA synchronous = FULL;
            PRAGMA busy_timeout = 5000;
            """;
        await cmd.ExecuteNonQueryAsync(ct);

        return conn;
    }

    public async Task<SqliteTransaction> BeginImmediateAsync(SqliteConnection conn, CancellationToken ct = default)
    {
        await using var beginCmd = conn.CreateCommand();
        beginCmd.CommandText = "BEGIN IMMEDIATE;";
        await beginCmd.ExecuteNonQueryAsync(ct);
        return new ImmediateTransactionWrapper(conn).Transaction;
    }

    /// <summary>
    /// Executes a write action inside a real SQLite BEGIN IMMEDIATE transaction.
    /// </summary>
    public async Task<T> RunInImmediateTransactionAsync<T>(
        Func<SqliteConnection, Task<T>> action,
        CancellationToken ct = default)
    {
        await using var conn = await OpenAsync(ct);
        await using (var begin = conn.CreateCommand())
        {
            begin.CommandText = "BEGIN IMMEDIATE;";
            await begin.ExecuteNonQueryAsync(ct);
        }

        try
        {
            var result = await action(conn);
            await using (var commit = conn.CreateCommand())
            {
                commit.CommandText = "COMMIT;";
                await commit.ExecuteNonQueryAsync(ct);
            }
            return result;
        }
        catch
        {
            try
            {
                await using var rollback = conn.CreateCommand();
                rollback.CommandText = "ROLLBACK;";
                await rollback.ExecuteNonQueryAsync(CancellationToken.None);
            }
            catch (SqliteException)
            {
                // Ignore secondary rollback error; rethrow original exception.
            }
            throw;
        }
    }

    private sealed class ImmediateTransactionWrapper(SqliteConnection conn)
    {
        public SqliteTransaction Transaction { get; } = conn.BeginTransaction();
    }
}
