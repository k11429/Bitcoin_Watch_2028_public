package com.bitcoinwatch.watchlist;

import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.MarketDataProperties;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class MarketCatalogController {
    private final WatchlistMarketClient client;
    private final MarketDataProperties settings;
    public MarketCatalogController(WatchlistMarketClient client, MarketDataProperties settings) { this.client = client; this.settings = settings; }
    public record Search(String provider, String query, Instant checkedAt, List<WatchlistCatalog.Market> markets,
            Set<String> cautionSymbols, int total, Integer nextOffset) { }
    @GetMapping("/api/v1/market/catalog")
    public ResponseEntity<Search> search(@RequestParam Map<String, String> query) {
        if (!Set.of("provider", "q", "offset").containsAll(query.keySet())) throw new IllegalArgumentException("지원하지 않는 검색 매개변수입니다.");
        String provider = query.getOrDefault("provider", "UPBIT"), term = query.getOrDefault("q", "").strip();
        int offset;
        try { offset = Integer.parseInt(query.getOrDefault("offset", "0")); }
        catch (NumberFormatException invalid) { throw new IllegalArgumentException("검색 위치가 올바르지 않습니다."); }
        if (term.length() > 40 || offset < 0 || offset > 10000 || !Set.of("UPBIT", "BINANCE_SPOT").contains(provider))
            throw new IllegalArgumentException("거래소·검색어·검색 위치를 확인해 주세요.");
        if (!settings.enabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "시장 수집이 비활성 상태입니다.");
        try {
            var catalogue = client.listings(MarketDataProviderId.valueOf(provider));
            String needle = term.toLowerCase(Locale.ROOT);
            var matches = catalogue.markets().stream().filter(m -> (m.symbol() + " " + m.name()).toLowerCase(Locale.ROOT).contains(needle)).toList();
            int end = Math.min(matches.size(), offset + 50);
            var page = matches.subList(Math.min(offset, matches.size()), end);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Search(provider, term, catalogue.checkedAt(), page,
                    catalogue.cautions(), matches.size(), end < matches.size() ? end : null));
        } catch (java.io.IOException failure) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "거래소 지원 목록을 확인하지 못했어요. 잠시 후 다시 시도해 주세요."); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE); }
    }
}
