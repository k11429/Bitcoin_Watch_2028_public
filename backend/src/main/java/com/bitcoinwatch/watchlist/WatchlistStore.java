package com.bitcoinwatch.watchlist;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class WatchlistStore {
    public static final int LIMIT = 10;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    public WatchlistStore(JdbcTemplate jdbc, Clock marketDataClock) { this.jdbc = jdbc; this.clock = marketDataClock; }
    public record Entry(String provider, String symbol, Instant addedAt) { }

    @Transactional(readOnly = true)
    public List<Entry> list(long userId) {
        return jdbc.query("SELECT provider,symbol,added_at FROM personal_watchlist WHERE user_id=? ORDER BY added_at,provider,symbol",
                (rs, row) -> new Entry(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant()), userId);
    }

    @Transactional
    public void change(long userId, WatchlistCatalog.Market market, boolean add) {
        // Serialize even the first insertion and the count limit across tabs/requests.
        if (jdbc.queryForList("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, userId).isEmpty())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var entries = list(userId);
        boolean exists = entries.stream().anyMatch(e -> e.provider().equals(market.provider().name()) && e.symbol().equals(market.symbol()));
        if (add == exists) return; // Idempotent retry, no duplicate membership event.
        if (add && entries.size() >= LIMIT) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "관심 시장은 최대 10개까지 등록할 수 있어요.");
        var at = Timestamp.from(clock.instant());
        if (add) jdbc.update("INSERT INTO personal_watchlist(user_id,provider,symbol,added_at) VALUES (?,?,?,?)",
                userId, market.provider().name(), market.symbol(), at);
        else jdbc.update("DELETE FROM personal_watchlist WHERE user_id=? AND provider=? AND symbol=?",
                userId, market.provider().name(), market.symbol());
        jdbc.update("INSERT INTO watchlist_membership_event(id,user_id,provider,symbol,action,occurred_at) VALUES (?,?,?,?,?,?)",
                UUID.randomUUID().toString(), userId, market.provider().name(), market.symbol(), add ? "ADD" : "REMOVE", at);
    }
}
