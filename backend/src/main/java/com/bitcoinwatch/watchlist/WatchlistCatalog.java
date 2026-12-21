package com.bitcoinwatch.watchlist;

import com.bitcoinwatch.market.MarketDataProviderId;
import java.util.List;
import java.util.stream.Stream;

/** Canonical market syntax. Actual listing authority is the exchange catalogue, never this parser. */
public final class WatchlistCatalog {
    private WatchlistCatalog() { }
    public record Market(MarketDataProviderId provider, String symbol, String asset, String quote, String name) {
        public String key() { return provider + ":" + symbol; }
        public Market benchmark() { return find(provider.name(), provider == MarketDataProviderId.UPBIT ? "KRW-BTC" : "BTCUSDT"); }
    }
    public static final List<Market> MARKETS = Stream.of(
            new String[]{"BTC", "비트코인"}, new String[]{"ETH", "이더리움"}, new String[]{"SOL", "솔라나"},
            new String[]{"XRP", "엑스알피"}, new String[]{"DOGE", "도지코인"})
            .flatMap(a -> Stream.of(new Market(MarketDataProviderId.BINANCE_SPOT, a[0] + "USDT", a[0], "USDT", a[1]),
                    new Market(MarketDataProviderId.UPBIT, "KRW-" + a[0], a[0], "KRW", a[1]))).toList();
    public static Market find(String provider, String symbol) {
        if (symbol == null || symbol.length() > 30) throw new IllegalArgumentException("올바른 종목 코드를 선택해 주세요.");
        var known = MARKETS.stream().filter(m -> m.provider().name().equals(provider) && m.symbol().equals(symbol)).findFirst();
        if (known.isPresent()) return known.get();
        if ("UPBIT".equals(provider) && symbol.matches("KRW-[A-Z0-9]{1,20}"))
            return new Market(MarketDataProviderId.UPBIT, symbol, symbol.substring(4), "KRW", symbol.substring(4));
        if ("BINANCE_SPOT".equals(provider) && symbol.matches("[A-Z0-9]{1,20}USDT"))
            return new Market(MarketDataProviderId.BINANCE_SPOT, symbol, symbol.substring(0, symbol.length() - 4), "USDT", symbol.substring(0, symbol.length() - 4));
        throw new IllegalArgumentException("Binance USDT 또는 Upbit KRW 시장을 선택해 주세요.");
    }
}
