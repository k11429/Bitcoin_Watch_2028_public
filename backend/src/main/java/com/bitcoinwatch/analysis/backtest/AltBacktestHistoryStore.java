package com.bitcoinwatch.analysis.backtest;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.timing.TimingEngine;
import com.bitcoinwatch.market.candle.CandleData;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AltBacktestHistoryStore {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    public AltBacktestHistoryStore(JdbcTemplate jdbc, Clock marketDataClock) { this.jdbc = jdbc; this.clock = marketDataClock; }
    public record Range(String provider, String symbol, String timeframe, Instant from, Instant through) { }
    public record Checkpoint(Range range, Instant cursorBefore, String status, int fetchedPages, String lastError) { }
    private static Timestamp ts(Instant at) { return Timestamp.from(at); }
    private Object[] key(Range range) { return new Object[]{range.provider(), range.symbol(), range.timeframe(), ts(range.from()), ts(range.through())}; }

    @Transactional
    public Checkpoint initialize(Range range) {
        var existing = checkpoint(range);
        if (existing != null) return existing;
        jdbc.update("""
            INSERT INTO alt_backtest_history_range(provider,symbol,timeframe,range_from,range_through,cursor_before,status,fetched_pages,updated_at)
            VALUES (?,?,?,?,?,?,'PENDING',0,?)
            """, range.provider(), range.symbol(), range.timeframe(), ts(range.from()), ts(range.through()), ts(range.through()), ts(clock.instant()));
        return checkpoint(range);
    }
    public Checkpoint checkpoint(Range range) {
        var rows = jdbc.query("""
            SELECT cursor_before,status,fetched_pages,last_error FROM alt_backtest_history_range
            WHERE provider=? AND symbol=? AND timeframe=? AND range_from=? AND range_through=?
            """, (rs,n) -> new Checkpoint(range, rs.getTimestamp(1).toInstant(), rs.getString(2), rs.getInt(3), rs.getString(4)), key(range));
        return rows.isEmpty() ? null : rows.getFirst();
    }
    public int count(Range range, Instant asOf) {
        return jdbc.queryForObject("""
            SELECT count(*) FROM alt_backtest_candle WHERE provider=? AND symbol=? AND timeframe=?
            AND open_time>=? AND close_time<=? AND received_at<=?
            """, Integer.class, range.provider(), range.symbol(), range.timeframe(), ts(range.from()), ts(range.through()), ts(asOf));
    }
    /** Only already-scanned portions may be reused; unrelated cursors cannot skip an extended request. */
    public boolean scanned(Range range, Instant from, Instant through) {
        return jdbc.queryForObject("""
            SELECT count(*) FROM alt_backtest_history_range WHERE provider=? AND symbol=? AND timeframe=?
            AND range_from<=? AND cursor_before<=? AND range_through>=?
            """, Integer.class, range.provider(), range.symbol(), range.timeframe(), ts(from), ts(from), ts(through)) > 0;
    }
    @Transactional
    public void savePage(Range range, Instant before, Instant next, List<CandleData> candles, boolean fetched, String status) {
        var checkpoint = checkpoint(range);
        if (checkpoint == null || !checkpoint.cursorBefore().equals(before) || next.isBefore(range.from()) || !next.isBefore(before))
            throw new IllegalStateException("과거 수집 위치가 변경되어 다시 확인해야 해요.");
        for (var candle : candles) {
            if (!range.provider().equals(candle.provider().name()) || !range.symbol().equals(candle.symbol()) || !range.timeframe().equals(candle.timeframe().code())
                    || candle.openTime().isBefore(next) || candle.closeTime().isAfter(before)) throw new IllegalStateException("저장 페이지의 종목·범위가 일치하지 않아요.");
            var existing = jdbc.query("""
                SELECT open_price,high_price,low_price,close_price,base_volume,quote_volume,close_time
                FROM alt_backtest_candle WHERE provider=? AND symbol=? AND timeframe=? AND open_time=?
                """, (rs,n) -> List.of(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant().toString()),
                    range.provider(), range.symbol(), range.timeframe(), ts(candle.openTime()));
            if (!existing.isEmpty()) {
                var values = List.of(candle.openPrice(), candle.highPrice(), candle.lowPrice(), candle.closePrice(), candle.baseVolume(), candle.quoteVolume());
                for (int index = 0; index < values.size(); index++) if (new BigDecimal(existing.getFirst().get(index)).compareTo(values.get(index)) != 0)
                    throw new IllegalStateException("보관한 원자료와 다른 과거 가격이 응답되어 자동 덮어쓰지 않아요.");
                if (!existing.getFirst().get(6).equals(candle.closeTime().toString())) throw new IllegalStateException("보관한 봉 마감 시각과 응답이 달라요.");
                continue; // Preserve first receivedAt and original decimal text on identical re-observation.
            }
            jdbc.update("""
                INSERT INTO alt_backtest_candle(provider,symbol,timeframe,open_time,close_time,open_price,high_price,low_price,close_price,
                    base_volume,quote_volume,event_at,received_at,stored_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, range.provider(), range.symbol(), range.timeframe(), ts(candle.openTime()), ts(candle.closeTime()),
                    candle.openPrice().toPlainString(), candle.highPrice().toPlainString(), candle.lowPrice().toPlainString(), candle.closePrice().toPlainString(),
                    candle.baseVolume().toPlainString(), candle.quoteVolume().toPlainString(), ts(candle.eventTime()), ts(candle.receivedAt()), ts(clock.instant()));
        }
        jdbc.update("""
            UPDATE alt_backtest_history_range SET cursor_before=?,status=?,fetched_pages=fetched_pages+?,last_error=NULL,updated_at=?
            WHERE provider=? AND symbol=? AND timeframe=? AND range_from=? AND range_through=?
            """, ts(next), status, fetched ? 1 : 0, ts(clock.instant()), range.provider(), range.symbol(), range.timeframe(), ts(range.from()), ts(range.through()));
    }
    @Transactional
    public void state(Range range, String status, String code) {
        jdbc.update("""
            UPDATE alt_backtest_history_range SET status=?,last_error=?,updated_at=?
            WHERE provider=? AND symbol=? AND timeframe=? AND range_from=? AND range_through=?
            """, status, code, ts(clock.instant()), range.provider(), range.symbol(), range.timeframe(), ts(range.from()), ts(range.through()));
    }
    @Transactional(readOnly = true)
    public List<TimingEngine.Bar> load(Range range, Instant asOf) {
        return jdbc.query("""
            SELECT open_time,close_time,open_price,high_price,low_price,close_price,base_volume,received_at
            FROM alt_backtest_candle WHERE provider=? AND symbol=? AND timeframe=?
            AND open_time>=? AND close_time<=? AND received_at<=? ORDER BY open_time
            """, (rs,n) -> bar(rs), range.provider(), range.symbol(), range.timeframe(), ts(range.from()), ts(range.through()), ts(asOf));
    }
    private TimingEngine.Bar bar(ResultSet rs) throws SQLException {
        return new TimingEngine.Bar(new PriceBar(rs.getTimestamp(1).toInstant(), new BigDecimal(rs.getString(3)), new BigDecimal(rs.getString(4)),
                new BigDecimal(rs.getString(5)), new BigDecimal(rs.getString(6)), new BigDecimal(rs.getString(7))), rs.getTimestamp(2).toInstant(), rs.getTimestamp(8).toInstant(), true);
    }
}
