package com.bitcoinwatch.watchlist;

import com.bitcoinwatch.security.AppUserPrincipal;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/me/watchlist")
public class WatchlistController {
    public static final String ACCOUNT_HEADER = "X-Watchlist-Account";
    private final WatchlistStore store;
    private final WatchlistMarketService markets;
    private final WatchlistMarketClient client;
    private final com.bitcoinwatch.analysis.signal.AltSignalService signals;
    public WatchlistController(WatchlistStore store, WatchlistMarketService markets, WatchlistMarketClient client,
            com.bitcoinwatch.analysis.signal.AltSignalService signals) { this.store = store; this.markets = markets; this.client = client; this.signals = signals; }
    public record Feed(long accountId, int limit, List<WatchlistCatalog.Market> catalog, List<WatchlistMarketService.View> items) { }
    public record SignalFeed(long accountId, com.bitcoinwatch.analysis.signal.AltSignalService.View analysis) { }

    @GetMapping("/signal")
    public ResponseEntity<SignalFeed> signal(@AuthenticationPrincipal AppUserPrincipal principal,
            @RequestHeader(value = ACCOUNT_HEADER, required = false) String expected, @RequestParam Map<String, String> query) {
        long userId = verify(principal, expected, Map.of());
        if (query.size() != 2 || !query.containsKey("provider") || !query.containsKey("symbol")) throw new IllegalArgumentException("provider와 symbol만 지정해 주세요.");
        var market = WatchlistCatalog.find(query.get("provider"), query.get("symbol"));
        if (store.list(userId).stream().noneMatch(e -> e.provider().equals(market.provider().name()) && e.symbol().equals(market.symbol())))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "내 관심목록에 등록된 종목만 분석할 수 있어요.");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new SignalFeed(userId, signals.view(market)));
    }

    @GetMapping
    public ResponseEntity<Feed> get(@AuthenticationPrincipal AppUserPrincipal principal,
            @RequestHeader(value = ACCOUNT_HEADER, required = false) String expected, @RequestParam Map<String, String> query) {
        long userId = verify(principal, expected, query);
        var views = store.list(userId).stream().map(e -> markets.view(client.describe(WatchlistCatalog.find(e.provider(), e.symbol())))).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Feed(userId, WatchlistStore.LIMIT, WatchlistCatalog.MARKETS, views));
    }
    @PostMapping
    public ResponseEntity<Void> add(@AuthenticationPrincipal AppUserPrincipal principal,
            @RequestHeader(value = ACCOUNT_HEADER, required = false) String expected, @RequestParam Map<String, String> query,
            @RequestBody JsonNode body) {
        long userId = verify(principal, expected, query);
        var market = selection(body);
        try {
            if (!client.listings(market.provider()).symbols().contains(market.symbol())) throw new IllegalArgumentException("현재 거래소 지원 목록에 없는 종목이에요.");
        } catch (java.io.IOException unavailable) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "거래소 지원 목록을 확인하지 못했어요."); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE); }
        store.change(userId, market, true);
        markets.view(market);
        signals.prepare(market);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
    @DeleteMapping
    public ResponseEntity<Void> remove(@AuthenticationPrincipal AppUserPrincipal principal,
            @RequestHeader(value = ACCOUNT_HEADER, required = false) String expected, @RequestParam Map<String, String> query,
            @RequestBody JsonNode body) {
        store.change(verify(principal, expected, query), selection(body), false);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
    private long verify(AppUserPrincipal principal, String expected, Map<String, String> query) {
        if (principal == null || principal.getId() == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if (!query.isEmpty() || expected == null) throw new IllegalArgumentException("계정 확인 헤더가 필요하며 조회 매개변수는 지원하지 않습니다.");
        if (!principal.getId().toString().equals(expected)) throw new ResponseStatusException(HttpStatus.CONFLICT, "로그인 계정이 변경되었습니다. 다시 로그인해 주세요.");
        return principal.getId();
    }
    private WatchlistCatalog.Market selection(JsonNode body) {
        if (body == null || !body.isObject() || body.size() != 2 || !body.path("provider").isTextual() || !body.path("symbol").isTextual())
            throw new IllegalArgumentException("provider와 symbol만 지정해 주세요.");
        return WatchlistCatalog.find(body.path("provider").asString(), body.path("symbol").asString());
    }
}
