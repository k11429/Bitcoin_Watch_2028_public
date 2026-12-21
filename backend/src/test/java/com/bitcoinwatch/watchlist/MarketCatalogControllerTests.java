package com.bitcoinwatch.watchlist;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.MarketDataProperties;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class MarketCatalogControllerTests {
    final WatchlistMarketClient client = mock(WatchlistMarketClient.class);
    final MarketDataProperties settings = mock(MarketDataProperties.class);
    final MarketCatalogController controller = new MarketCatalogController(client, settings);
    @Test void paginatesAndSearchesActualCatalogWithoutFixedFiveAssetLimit() throws Exception {
        when(settings.enabled()).thenReturn(true);
        var markets = IntStream.range(0, 120).mapToObj(i -> WatchlistCatalog.find("UPBIT", "KRW-ALT" + i)).toList();
        when(client.listings(MarketDataProviderId.UPBIT)).thenReturn(new WatchlistMarketClient.Listings(Set.of(), Instant.now(), markets, Set.of()));
        var first = controller.search(Map.of("provider", "UPBIT")).getBody();
        assertThat(first.markets()).hasSize(50); assertThat(first.total()).isEqualTo(120); assertThat(first.nextOffset()).isEqualTo(50);
        var last = controller.search(Map.of("provider", "UPBIT", "offset", "100")).getBody();
        assertThat(last.markets()).hasSize(20); assertThat(last.nextOffset()).isNull();
        assertThat(controller.search(Map.of("q", "alt119")).getBody().markets()).hasSize(1);
        assertThat(controller.search(Map.of("offset", "1000")).getBody().markets()).isEmpty();
    }
    @Test void validatesBeforeFetchingAndReturnsUnavailableWithoutStaticFallback() throws Exception {
        for (var query : List.of(Map.of("provider", "BYBIT"), Map.of("offset", "-1"), Map.of("offset", "x"), Map.of("q", "x".repeat(41)), Map.of("userId", "1")))
            assertThatThrownBy(() -> controller.search(query)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(client);
        when(settings.enabled()).thenReturn(true);
        when(client.listings(MarketDataProviderId.UPBIT)).thenThrow(new java.io.IOException("fixture"));
        assertThatThrownBy(() -> controller.search(Map.of())).isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(503));
    }
}
