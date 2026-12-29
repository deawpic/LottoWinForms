using System.Text;
using Dapper;
using Lotto.Application.Interfaces;
using Lotto.Domain.Entities;
using Lotto.Domain.Enums;
using Lotto.Domain.Services;
using Microsoft.Data.Sqlite;

namespace Lotto.Infrastructure.Persistence;

public sealed class LottoRepository(SqliteConnectionFactory factory) : ILottoRepository
{
    public string DatabasePath => factory.DatabasePath;

    private static string UtcNowIso() => DateTime.UtcNow.ToString("O");

    public Task InitializeDatabaseAsync(CancellationToken ct = default) =>
        SchemaMigrator.MigrateAsync(factory, ct);

    public async Task<IReadOnlyList<DrawPeriod>> GetPeriodsAsync(CancellationToken ct = default)
    {
        await using var conn = await factory.OpenAsync(ct);
        var rows = await conn.QueryAsync<PeriodRow>(new CommandDefinition(
            """
            SELECT id, period_code, title, status, created_at, updated_at
            FROM draw_periods
            ORDER BY id DESC;
            """,
            cancellationToken: ct));

        return rows.Select(static r => new DrawPeriod(
            r.id, r.period_code, r.title,
            BetTypeExtensions.ParsePeriodStatus(r.status),
            r.created_at, r.updated_at)).ToList();
    }

    public async Task<DrawPeriod?> GetPeriodByIdAsync(long periodId, CancellationToken ct = default)
    {
        await using var conn = await factory.OpenAsync(ct);
        var r = await conn.QuerySingleOrDefaultAsync<PeriodRow>(new CommandDefinition(
            """
            SELECT id, period_code, title, status, created_at, updated_at
            FROM draw_periods
            WHERE id = @PeriodId;
            """,
            new { PeriodId = periodId },
            cancellationToken: ct));

        return r is null ? null : new DrawPeriod(
            r.id, r.period_code, r.title,
            BetTypeExtensions.ParsePeriodStatus(r.status),
            r.created_at, r.updated_at);
    }

    public Task<DrawPeriod> CreatePeriodAsync(string periodCode, string title, CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            string now = UtcNowIso();
            long id = await conn.ExecuteScalarAsync<long>(new CommandDefinition(
                """
                INSERT INTO draw_periods (period_code, title, status, created_at, updated_at)
                VALUES (@Code, @Title, 'OPEN', @Now, @Now);
                SELECT last_insert_rowid();
                """,
                new { Code = periodCode, Title = title, Now = now },
                cancellationToken: ct));

            foreach (var kv in PayoutCalculator.DefaultBaseRates)
            {
                await conn.ExecuteAsync(new CommandDefinition(
                    """
                    INSERT INTO payout_rates (period_id, bet_type, base_rate, updated_at)
                    VALUES (@PeriodId, @BetType, @BaseRate, @Now);
                    """,
                    new { PeriodId = id, BetType = kv.Key.ToDbCode(), BaseRate = kv.Value, Now = now },
                    cancellationToken: ct));
            }

            foreach (var bt in BetTypeExtensions.CutEligibleTypes)
            {
                await conn.ExecuteAsync(new CommandDefinition(
                    """
                    INSERT INTO risk_cut_configs (period_id, bet_type, rank_value, selected_formula, updated_at)
                    VALUES (@PeriodId, @BetType, @RankValue, 1, @Now);
                    """,
                    new { PeriodId = id, BetType = bt.ToDbCode(), RankValue = bt.DefaultRank(), Now = now },
                    cancellationToken: ct));
            }

            return new DrawPeriod(id, periodCode, title, PeriodStatus.Open, now, now);
        }, ct);

    public async Task UpdatePeriodStatusAsync(long periodId, PeriodStatus status, CancellationToken ct = default)
    {
        await factory.RunInImmediateTransactionAsync(async conn =>
        {
            await conn.ExecuteAsync(new CommandDefinition(
                """
                UPDATE draw_periods
                SET status = @Status, updated_at = @Now
                WHERE id = @PeriodId;
                """,
                new { PeriodId = periodId, Status = status.ToDbCode(), Now = UtcNowIso() },
                cancellationToken: ct));
            return 0;
        }, ct);
    }

    public async Task<IReadOnlyDictionary<BetType, int>> GetPayoutRatesAsync(long periodId, CancellationToken ct = default)
    {
        await using var conn = await factory.OpenAsync(ct);
        var rows = await conn.QueryAsync<RateRow>(new CommandDefinition(
            """
            SELECT bet_type, base_rate
            FROM payout_rates
            WHERE period_id = @PeriodId;
            """,
            new { PeriodId = periodId },
            cancellationToken: ct));

        var dict = new Dictionary<BetType, int>(PayoutCalculator.DefaultBaseRates);
        foreach (var r in rows)
            dict[BetTypeExtensions.ParseDbCode(r.bet_type)] = (int)r.base_rate;
        return dict;
    }

    public Task SavePayoutRatesAsync(long periodId, IReadOnlyDictionary<BetType, int> rates, CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            string now = UtcNowIso();
            foreach (var kv in rates)
            {
                await conn.ExecuteAsync(new CommandDefinition(
                    """
                    INSERT INTO payout_rates (period_id, bet_type, base_rate, updated_at)
                    VALUES (@PeriodId, @BetType, @BaseRate, @Now)
                    ON CONFLICT(period_id, bet_type) DO UPDATE SET
                        base_rate = excluded.base_rate,
                        updated_at = excluded.updated_at;
                    """,
                    new { PeriodId = periodId, BetType = kv.Key.ToDbCode(), BaseRate = kv.Value, Now = now },
                    cancellationToken: ct));
            }
            return 0;
        }, ct);

    public async Task<IReadOnlyList<NumberLimit>> GetNumberLimitsAsync(long periodId, int digitLength, CancellationToken ct = default)
    {
        await using var conn = await factory.OpenAsync(ct);
        var rows = await conn.QueryAsync<LimitRow>(new CommandDefinition(
            """
            SELECT period_id, digit_length, number_text, multiplier_bps
            FROM number_limits
            WHERE period_id = @PeriodId AND digit_length = @DigitLength
            ORDER BY number_text ASC;
            """,
            new { PeriodId = periodId, DigitLength = digitLength },
            cancellationToken: ct));

        return rows.Select(static r => new NumberLimit(
            r.period_id, (int)r.digit_length, r.number_text, r.multiplier_bps / 10_000m)).ToList();
    }

    public Task UpsertNumberLimitAsync(long periodId, int digitLength, string numberText, decimal multiplier, CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            int bps = (int)decimal.Round(multiplier * 10_000m, 0, MidpointRounding.AwayFromZero);
            await conn.ExecuteAsync(new CommandDefinition(
                """
                INSERT INTO number_limits (period_id, digit_length, number_text, multiplier_bps)
                VALUES (@PeriodId, @DigitLength, @NumberText, @Bps)
                ON CONFLICT(period_id, digit_length, number_text) DO UPDATE SET
                    multiplier_bps = excluded.multiplier_bps;
                """,
                new { PeriodId = periodId, DigitLength = digitLength, NumberText = numberText, Bps = bps },
                cancellationToken: ct));
            return 0;
        }, ct);

    public Task DeleteNumberLimitAsync(long periodId, int digitLength, string numberText, CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            await conn.ExecuteAsync(new CommandDefinition(
                """
                DELETE FROM number_limits
                WHERE period_id = @PeriodId AND digit_length = @DigitLength AND number_text = @NumberText;
                """,
                new { PeriodId = periodId, DigitLength = digitLength, NumberText = numberText },
                cancellationToken: ct));
            return 0;
        }, ct);

    public Task ReplaceNumberLimitsAsync(long periodId, IReadOnlyList<NumberLimit> limits, CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            await conn.ExecuteAsync(new CommandDefinition(
                "DELETE FROM number_limits WHERE period_id = @PeriodId;",
                new { PeriodId = periodId },
                cancellationToken: ct));

            foreach (var l in limits)
            {
                await conn.ExecuteAsync(new CommandDefinition(
                    """
                    INSERT INTO number_limits (period_id, digit_length, number_text, multiplier_bps)
                    VALUES (@PeriodId, @DigitLength, @NumberText, @Bps)
                    ON CONFLICT(period_id, digit_length, number_text) DO UPDATE SET
                        multiplier_bps = excluded.multiplier_bps;
                    """,
                    new { PeriodId = periodId, l.DigitLength, l.NumberText, Bps = l.MultiplierBps },
                    cancellationToken: ct));
            }
            return 0;
        }, ct);

    public Task<long> InsertSlipWithLinesAsync(
        long periodId,
        string customerName,
        EntryMode entryMode,
        string rawInput,
        IReadOnlyList<BetLineDraft> lines,
        CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            string now = UtcNowIso();
            long customerId = await EnsureCustomerIdAsync(conn, customerName, now, ct);

            long slipId = await conn.ExecuteScalarAsync<long>(new CommandDefinition(
                """
                INSERT INTO bet_slips (period_id, customer_id, entry_mode, raw_input, created_at)
                VALUES (@PeriodId, @CustomerId, @EntryMode, @RawInput, @Now);
                SELECT last_insert_rowid();
                """,
                new { PeriodId = periodId, CustomerId = customerId, EntryMode = entryMode.ToDbCode(), RawInput = rawInput, Now = now },
                cancellationToken: ct));

            foreach (var line in lines)
            {
                await conn.ExecuteAsync(new CommandDefinition(
                    """
                    INSERT INTO bet_lines (period_id, slip_id, customer_id, bet_type, number_text, amount_scaled, created_at)
                    VALUES (@PeriodId, @SlipId, @CustomerId, @BetType, @NumberText, @AmountScaled, @Now);
                    """,
                    new
                    {
                        PeriodId = periodId,
                        SlipId = slipId,
                        CustomerId = customerId,
                        BetType = line.BetType.ToDbCode(),
                        line.NumberText,
                        AmountScaled = MoneyScale.ToScaled(line.Amount),
                        Now = now
                    },
                    cancellationToken: ct));
            }

            return slipId;
        }, ct);

    public Task<int> BulkImportBetsAsync(
        long periodId,
        IReadOnlyList<(string CustomerName, EntryMode Mode, string RawInput, IReadOnlyList<BetLineDraft> Lines)> slips,
        CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            string now = UtcNowIso();
            var customerCache = new Dictionary<string, long>(StringComparer.OrdinalIgnoreCase);
            int totalLines = 0;

            foreach (var slip in slips)
            {
                if (!customerCache.TryGetValue(slip.CustomerName, out long customerId))
                {
                    customerId = await EnsureCustomerIdAsync(conn, slip.CustomerName, now, ct);
                    customerCache[slip.CustomerName] = customerId;
                }

                long slipId = await conn.ExecuteScalarAsync<long>(new CommandDefinition(
                    """
                    INSERT INTO bet_slips (period_id, customer_id, entry_mode, raw_input, created_at)
                    VALUES (@PeriodId, @CustomerId, @EntryMode, @RawInput, @Now);
                    SELECT last_insert_rowid();
                    """,
                    new { PeriodId = periodId, CustomerId = customerId, EntryMode = slip.Mode.ToDbCode(), slip.RawInput, Now = now },
                    cancellationToken: ct));

                foreach (var line in slip.Lines)
                {
                    await conn.ExecuteAsync(new CommandDefinition(
                        """
                        INSERT INTO bet_lines (period_id, slip_id, customer_id, bet_type, number_text, amount_scaled, created_at)
                        VALUES (@PeriodId, @SlipId, @CustomerId, @BetType, @NumberText, @AmountScaled, @Now);
                        """,
                        new
                        {
                            PeriodId = periodId,
                            SlipId = slipId,
                            CustomerId = customerId,
                            BetType = line.BetType.ToDbCode(),
                            line.NumberText,
                            AmountScaled = MoneyScale.ToScaled(line.Amount),
                            Now = now
                        },
                        cancellationToken: ct));
                    totalLines++;
                }
            }

            return totalLines;
        }, ct);

    public async Task<IReadOnlyList<BetLine>> GetBetLinesAsync(
        long periodId,
        BetType? betType = null,
        string? customerFilter = null,
        string? numberFilter = null,
        CancellationToken ct = default)
    {
        var sql = new StringBuilder("""
            SELECT bl.id, bl.period_id, bl.slip_id, bl.customer_id, c.name AS customer_name,
                   bl.bet_type, bl.number_text, bl.amount_scaled, bl.created_at
            FROM bet_lines bl
            INNER JOIN customers c ON c.id = bl.customer_id
            WHERE bl.period_id = @PeriodId
            """);

        var param = new DynamicParameters();
        param.Add("PeriodId", periodId);

        if (betType.HasValue)
        {
            sql.Append(" AND bl.bet_type = @BetType");
            param.Add("BetType", betType.Value.ToDbCode());
        }

        if (!string.IsNullOrWhiteSpace(customerFilter))
        {
            sql.Append(" AND c.name LIKE @CustomerLike");
            param.Add("CustomerLike", $"%{customerFilter.Trim()}%");
        }

        if (!string.IsNullOrWhiteSpace(numberFilter))
        {
            sql.Append(" AND bl.number_text LIKE @NumberLike");
            param.Add("NumberLike", $"%{numberFilter.Trim()}%");
        }

        sql.Append(" ORDER BY bl.id DESC;");

        await using var conn = await factory.OpenAsync(ct);
        var rows = await conn.QueryAsync<BetLineRow>(new CommandDefinition(sql.ToString(), param, cancellationToken: ct));

        return rows.Select(static r => new BetLine(
            r.id, r.period_id, r.slip_id, r.customer_id, r.customer_name,
            BetTypeExtensions.ParseDbCode(r.bet_type),
            r.number_text,
            MoneyScale.FromScaled(r.amount_scaled),
            r.created_at)).ToList();
    }

    public async Task<IReadOnlyList<BetSlip>> GetRecentSlipsAsync(long periodId, int limit = 200, CancellationToken ct = default)
    {
        await using var conn = await factory.OpenAsync(ct);
        var rows = await conn.QueryAsync<BetSlipRow>(new CommandDefinition(
            """
            SELECT bs.id, bs.period_id, bs.customer_id, c.name AS customer_name,
                   bs.entry_mode, bs.raw_input, bs.created_at
            FROM bet_slips bs
            INNER JOIN customers c ON c.id = bs.customer_id
            WHERE bs.period_id = @PeriodId
            ORDER BY bs.id DESC
            LIMIT @Limit;
            """,
            new { PeriodId = periodId, Limit = Math.Clamp(limit, 1, 1000) },
            cancellationToken: ct));

        return rows.Select(static r => new BetSlip(
            r.id, r.period_id, r.customer_id, r.customer_name,
            ParseEntryMode(r.entry_mode), r.raw_input, r.created_at)).ToList();
    }

    public Task<int> DeleteLastSlipAsync(long periodId, CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            long? lastId = await conn.ExecuteScalarAsync<long?>(new CommandDefinition(
                "SELECT id FROM bet_slips WHERE period_id = @PeriodId ORDER BY id DESC LIMIT 1;",
                new { PeriodId = periodId },
                cancellationToken: ct));

            if (!lastId.HasValue) return 0;

            return await conn.ExecuteAsync(new CommandDefinition(
                "DELETE FROM bet_slips WHERE id = @SlipId AND period_id = @PeriodId;",
                new { SlipId = lastId.Value, PeriodId = periodId },
                cancellationToken: ct));
        }, ct);

    public Task<int> DeleteSlipAsync(long periodId, long slipId, CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
            await conn.ExecuteAsync(new CommandDefinition(
                "DELETE FROM bet_slips WHERE id = @SlipId AND period_id = @PeriodId;",
                new { SlipId = slipId, PeriodId = periodId },
                cancellationToken: ct)), ct);

    public Task<int> DeleteSlipsByEntryModeAsync(long periodId, EntryMode mode, CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            string entryMode = mode.ToDbCode();
            await conn.ExecuteAsync(new CommandDefinition(
                """
                DELETE FROM bet_lines
                WHERE period_id = @PeriodId
                  AND slip_id IN (
                      SELECT id FROM bet_slips
                      WHERE period_id = @PeriodId AND entry_mode = @EntryMode
                  );
                """,
                new { PeriodId = periodId, EntryMode = entryMode },
                cancellationToken: ct));

            return await conn.ExecuteAsync(new CommandDefinition(
                """
                DELETE FROM bet_slips
                WHERE period_id = @PeriodId AND entry_mode = @EntryMode;
                """,
                new { PeriodId = periodId, EntryMode = entryMode },
                cancellationToken: ct));
        }, ct);

    public Task<(int DeletedRows, decimal DeletedAmount)> DeleteBetLinesAsync(
        long periodId,
        IReadOnlyList<long> lineIds,
        CancellationToken ct = default)
    {
        if (lineIds.Count == 0)
            return Task.FromResult((0, 0m));

        var distinctIds = lineIds.Distinct().ToArray();
        return factory.RunInImmediateTransactionAsync(async conn =>
        {
            int totalDeleted = 0;
            long totalScaled = 0;

            foreach (var chunk in distinctIds.Chunk(500))
            {
                var totals = await conn.QuerySingleAsync<TotalsRow>(new CommandDefinition(
                    """
                    SELECT COUNT(*) AS cnt, CAST(COALESCE(SUM(amount_scaled), 0) AS INTEGER) AS total_scaled
                    FROM bet_lines
                    WHERE period_id = @PeriodId AND id IN @Ids;
                    """,
                    new { PeriodId = periodId, Ids = chunk },
                    cancellationToken: ct));

                int deleted = await conn.ExecuteAsync(new CommandDefinition(
                    "DELETE FROM bet_lines WHERE period_id = @PeriodId AND id IN @Ids;",
                    new { PeriodId = periodId, Ids = chunk },
                    cancellationToken: ct));

                totalDeleted += deleted;
                totalScaled += totals.total_scaled;
            }

            // Clean up orphan slips
            if (totalDeleted > 0)
            {
                await conn.ExecuteAsync(new CommandDefinition(
                    """
                    DELETE FROM bet_slips
                    WHERE period_id = @PeriodId
                      AND NOT EXISTS (SELECT 1 FROM bet_lines bl WHERE bl.slip_id = bet_slips.id);
                    """,
                    new { PeriodId = periodId },
                    cancellationToken: ct));
            }

            return (totalDeleted, MoneyScale.FromScaled(totalScaled));
        }, ct);
    }

    public Task<(int DeletedRows, decimal DeletedAmount)> ClearBetsAsync(long periodId, BetType? betType, CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            if (betType.HasValue)
            {
                var totals = await conn.QuerySingleAsync<TotalsRow>(new CommandDefinition(
                    """
                    SELECT COUNT(*) AS cnt, COALESCE(SUM(amount_scaled), 0) AS total_scaled
                    FROM bet_lines
                    WHERE period_id = @PeriodId AND bet_type = @BetType;
                    """,
                    new { PeriodId = periodId, BetType = betType.Value.ToDbCode() },
                    cancellationToken: ct));

                await conn.ExecuteAsync(new CommandDefinition(
                    "DELETE FROM bet_lines WHERE period_id = @PeriodId AND bet_type = @BetType;",
                    new { PeriodId = periodId, BetType = betType.Value.ToDbCode() },
                    cancellationToken: ct));

                // Clean up orphan slips
                await conn.ExecuteAsync(new CommandDefinition(
                    """
                    DELETE FROM bet_slips
                    WHERE period_id = @PeriodId
                      AND NOT EXISTS (SELECT 1 FROM bet_lines bl WHERE bl.slip_id = bet_slips.id);
                    """,
                    new { PeriodId = periodId },
                    cancellationToken: ct));

                return ((int)totals.cnt, MoneyScale.FromScaled(totals.total_scaled));
            }
            else
            {
                var totals = await conn.QuerySingleAsync<TotalsRow>(new CommandDefinition(
                    """
                    SELECT COUNT(*) AS cnt, COALESCE(SUM(amount_scaled), 0) AS total_scaled
                    FROM bet_lines
                    WHERE period_id = @PeriodId;
                    """,
                    new { PeriodId = periodId },
                    cancellationToken: ct));

                await conn.ExecuteAsync(new CommandDefinition(
                    "DELETE FROM bet_slips WHERE period_id = @PeriodId;",
                    new { PeriodId = periodId },
                    cancellationToken: ct));

                return ((int)totals.cnt, MoneyScale.FromScaled(totals.total_scaled));
            }
        }, ct);

    public async Task<(int Count, decimal TotalAmount)> GetBetTotalsAsync(long periodId, BetType? betType = null, CancellationToken ct = default)
    {
        await using var conn = await factory.OpenAsync(ct);
        if (betType.HasValue)
        {
            var r = await conn.QuerySingleAsync<TotalsRow>(new CommandDefinition(
                """
                SELECT COUNT(*) AS cnt, CAST(COALESCE(SUM(amount_scaled), 0) AS INTEGER) AS total_scaled
                FROM bet_lines
                WHERE period_id = @PeriodId AND bet_type = @BetType;
                """,
                new { PeriodId = periodId, BetType = betType.Value.ToDbCode() },
                cancellationToken: ct));
            return ((int)r.cnt, MoneyScale.FromScaled(r.total_scaled));
        }
        else
        {
            var r = await conn.QuerySingleAsync<TotalsRow>(new CommandDefinition(
                """
                SELECT COUNT(*) AS cnt, CAST(COALESCE(SUM(amount_scaled), 0) AS INTEGER) AS total_scaled
                FROM bet_lines
                WHERE period_id = @PeriodId;
                """,
                new { PeriodId = periodId },
                cancellationToken: ct));
            return ((int)r.cnt, MoneyScale.FromScaled(r.total_scaled));
        }
    }

    public async Task<IReadOnlyList<NumberAggregate>> GetNumberAggregatesAsync(long periodId, BetType betType, CancellationToken ct = default)
    {
        await using var conn = await factory.OpenAsync(ct);
        var rows = await conn.QueryAsync<AggRow>(new CommandDefinition(
            """
            SELECT number_text, CAST(COALESCE(SUM(amount_scaled), 0) AS INTEGER) AS total_scaled
            FROM bet_lines
            WHERE period_id = @PeriodId AND bet_type = @BetType
            GROUP BY number_text
            ORDER BY number_text ASC;
            """,
            new { PeriodId = periodId, BetType = betType.ToDbCode() },
            cancellationToken: ct));

        return rows.Select(static r => new NumberAggregate(r.number_text, MoneyScale.FromScaled(r.total_scaled))).ToList();
    }

    public async Task<decimal> GetToadAdjustmentTotalAsync(long periodId, CancellationToken ct = default)
    {
        await using var conn = await factory.OpenAsync(ct);
        long scaled = await conn.ExecuteScalarAsync<long>(new CommandDefinition(
            """
            SELECT CAST(COALESCE(SUM(amount_scaled), 0) AS INTEGER)
            FROM bet_lines
            WHERE period_id = @PeriodId AND bet_type = 'THREE_TOAD_ADJ';
            """,
            new { PeriodId = periodId },
            cancellationToken: ct));

        return MoneyScale.FromScaled(scaled);
    }

    public async Task<RiskCutConfig?> GetRiskCutConfigAsync(long periodId, BetType betType, CancellationToken ct = default)
    {
        await using var conn = await factory.OpenAsync(ct);
        var r = await conn.QuerySingleOrDefaultAsync<CutConfigRow>(new CommandDefinition(
            """
            SELECT period_id, bet_type, rank_value, selected_formula, updated_at
            FROM risk_cut_configs
            WHERE period_id = @PeriodId AND bet_type = @BetType;
            """,
            new { PeriodId = periodId, BetType = betType.ToDbCode() },
            cancellationToken: ct));

        return r is null ? null : new RiskCutConfig(
            r.period_id,
            BetTypeExtensions.ParseDbCode(r.bet_type),
            (int)r.rank_value,
            (RiskFormula)Math.Clamp((int)r.selected_formula, 1, 3),
            r.updated_at);
    }

    public Task SaveRiskCutConfigAsync(long periodId, BetType betType, int rankValue, RiskFormula selectedFormula, CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            await conn.ExecuteAsync(new CommandDefinition(
                """
                INSERT INTO risk_cut_configs (period_id, bet_type, rank_value, selected_formula, updated_at)
                VALUES (@PeriodId, @BetType, @RankValue, @Formula, @Now)
                ON CONFLICT(period_id, bet_type) DO UPDATE SET
                    rank_value = excluded.rank_value,
                    selected_formula = excluded.selected_formula,
                    updated_at = excluded.updated_at;
                """,
                new { PeriodId = periodId, BetType = betType.ToDbCode(), RankValue = rankValue, Formula = (int)selectedFormula, Now = UtcNowIso() },
                cancellationToken: ct));
            return 0;
        }, ct);

    public async Task<DrawResults> GetDrawResultsAsync(long periodId, CancellationToken ct = default)
    {
        await using var conn = await factory.OpenAsync(ct);
        var rows = await conn.QueryAsync<ResultSlotRow>(new CommandDefinition(
            """
            SELECT slot_code, number_text
            FROM draw_results
            WHERE period_id = @PeriodId;
            """,
            new { PeriodId = periodId },
            cancellationToken: ct));

        var map = rows.ToDictionary(static r => r.slot_code, static r => r.number_text, StringComparer.Ordinal);
        string? Get(string key) => map.TryGetValue(key, out var v) ? v : "-";

        return new DrawResults(
            Get("TWO_UP"), Get("TWO_DOWN"), Get("THREE_UP"),
            Get("THREE_DOWN_1"), Get("THREE_DOWN_2"), Get("THREE_DOWN_3"), Get("THREE_DOWN_4"),
            Get("RUN_TWO_1"), Get("RUN_TWO_2"),
            Get("RUN_THREE_1"), Get("RUN_THREE_2"), Get("RUN_THREE_3"));
    }

    public Task SaveDrawResultsAsync(long periodId, DrawResults results, CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            foreach (var (slot, value) in results.ToSlotPairs())
            {
                await conn.ExecuteAsync(new CommandDefinition(
                    """
                    INSERT INTO draw_results (period_id, slot_code, number_text)
                    VALUES (@PeriodId, @SlotCode, @NumberText)
                    ON CONFLICT(period_id, slot_code) DO UPDATE SET
                        number_text = excluded.number_text;
                    """,
                    new { PeriodId = periodId, SlotCode = slot, NumberText = value },
                    cancellationToken: ct));
            }
            return 0;
        }, ct);

    public async Task<IReadOnlyList<Customer>> GetCustomersAsync(CancellationToken ct = default)
    {
        await using var conn = await factory.OpenAsync(ct);
        var rows = await conn.QueryAsync<CustomerRow>(new CommandDefinition(
            """
            SELECT id, name, note, created_at
            FROM customers
            ORDER BY name ASC;
            """,
            cancellationToken: ct));

        return rows.Select(static r => new Customer(r.id, r.name, r.note, r.created_at)).ToList();
    }

    public Task LogAuditAsync(long? periodId, string action, string detailJson, CancellationToken ct = default) =>
        factory.RunInImmediateTransactionAsync(async conn =>
        {
            await conn.ExecuteAsync(new CommandDefinition(
                """
                INSERT INTO audit_logs (period_id, action, detail_json, created_at)
                VALUES (@PeriodId, @Action, @DetailJson, @Now);
                """,
                new { PeriodId = periodId, Action = action, DetailJson = detailJson, Now = UtcNowIso() },
                cancellationToken: ct));
            return 0;
        }, ct);

    public async Task<IReadOnlyList<AuditLogEntry>> GetAuditLogsAsync(long? periodId, int limit = 100, CancellationToken ct = default)
    {
        await using var conn = await factory.OpenAsync(ct);
        var rows = periodId.HasValue
            ? await conn.QueryAsync<AuditRow>(new CommandDefinition(
                """
                SELECT id, period_id, action, detail_json, created_at
                FROM audit_logs
                WHERE period_id = @PeriodId
                ORDER BY id DESC LIMIT @Limit;
                """,
                new { PeriodId = periodId.Value, Limit = Math.Clamp(limit, 1, 500) },
                cancellationToken: ct))
            : await conn.QueryAsync<AuditRow>(new CommandDefinition(
                """
                SELECT id, period_id, action, detail_json, created_at
                FROM audit_logs
                ORDER BY id DESC LIMIT @Limit;
                """,
                new { Limit = Math.Clamp(limit, 1, 500) },
                cancellationToken: ct));

        return rows.Select(static r => new AuditLogEntry(r.id, r.period_id, r.action, r.detail_json, r.created_at)).ToList();
    }

    private static async Task<long> EnsureCustomerIdAsync(SqliteConnection conn, string name, string now, CancellationToken ct)
    {
        var trimmed = name.Trim();
        long? existing = await conn.ExecuteScalarAsync<long?>(new CommandDefinition(
            "SELECT id FROM customers WHERE name = @Name LIMIT 1;",
            new { Name = trimmed },
            cancellationToken: ct));

        if (existing.HasValue) return existing.Value;

        return await conn.ExecuteScalarAsync<long>(new CommandDefinition(
            """
            INSERT INTO customers (name, note, created_at)
            VALUES (@Name, '', @Now);
            SELECT last_insert_rowid();
            """,
            new { Name = trimmed, Now = now },
            cancellationToken: ct));
    }

    private static EntryMode ParseEntryMode(string code) => code switch
    {
        "TWO_DIRECT" => EntryMode.TwoDirect,
        "THREE_DIRECT_TOAD" => EntryMode.ThreeDirectToad,
        "THREE_PERM" => EntryMode.ThreePerm,
        "RUN" => EntryMode.Run,
        "DOOR_19" => EntryMode.Door19,
        "IMPORT_XLSM" => EntryMode.ImportXlsm,
        _ => EntryMode.TwoDirect
    };

    private sealed class PeriodRow
    {
        public long id { get; set; }
        public string period_code { get; set; } = string.Empty;
        public string title { get; set; } = string.Empty;
        public string status { get; set; } = "OPEN";
        public string created_at { get; set; } = string.Empty;
        public string updated_at { get; set; } = string.Empty;
    }

    private sealed class RateRow
    {
        public string bet_type { get; set; } = string.Empty;
        public long base_rate { get; set; }
    }

    private sealed class LimitRow
    {
        public long period_id { get; set; }
        public long digit_length { get; set; }
        public string number_text { get; set; } = string.Empty;
        public long multiplier_bps { get; set; }
    }

    private sealed class BetLineRow
    {
        public long id { get; set; }
        public long period_id { get; set; }
        public long slip_id { get; set; }
        public long customer_id { get; set; }
        public string customer_name { get; set; } = string.Empty;
        public string bet_type { get; set; } = string.Empty;
        public string number_text { get; set; } = string.Empty;
        public long amount_scaled { get; set; }
        public string created_at { get; set; } = string.Empty;
    }

    private sealed class BetSlipRow
    {
        public long id { get; set; }
        public long period_id { get; set; }
        public long customer_id { get; set; }
        public string customer_name { get; set; } = string.Empty;
        public string entry_mode { get; set; } = string.Empty;
        public string raw_input { get; set; } = string.Empty;
        public string created_at { get; set; } = string.Empty;
    }

    private sealed class TotalsRow
    {
        public long cnt { get; set; }
        public long total_scaled { get; set; }
    }

    private sealed class AggRow
    {
        public string number_text { get; set; } = string.Empty;
        public long total_scaled { get; set; }
    }

    private sealed class CutConfigRow
    {
        public long period_id { get; set; }
        public string bet_type { get; set; } = string.Empty;
        public long rank_value { get; set; }
        public long selected_formula { get; set; }
        public string updated_at { get; set; } = string.Empty;
    }

    private sealed class ResultSlotRow
    {
        public string slot_code { get; set; } = string.Empty;
        public string number_text { get; set; } = string.Empty;
    }

    private sealed class CustomerRow
    {
        public long id { get; set; }
        public string name { get; set; } = string.Empty;
        public string note { get; set; } = string.Empty;
        public string created_at { get; set; } = string.Empty;
    }

    private sealed class AuditRow
    {
        public long id { get; set; }
        public long? period_id { get; set; }
        public string action { get; set; } = string.Empty;
        public string detail_json { get; set; } = string.Empty;
        public string created_at { get; set; } = string.Empty;
    }
}
