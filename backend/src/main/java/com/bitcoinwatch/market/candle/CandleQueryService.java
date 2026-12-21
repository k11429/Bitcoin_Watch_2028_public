package com.bitcoinwatch.market.candle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import com.bitcoinwatch.market.MarketDataProviderId;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CandleQueryService {

    private final MarketCandleRepository repository;

    public CandleQueryService(MarketCandleRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<MarketCandle> latest(
            MarketDataProviderId provider,
            String symbol,
            CandleTimeframe timeframe,
            int limit
    ) {
        if (limit < 1 || limit > 1000) {
            throw new IllegalArgumentException("limit은 1~1000이어야 합니다.");
        }
        String normalizedSymbol = normalizeSymbol(symbol);
        List<MarketCandle> descending = repository
                .findByProviderAndSymbolAndTimeframeOrderByOpenTimeDesc(
                        provider, normalizedSymbol, timeframe, PageRequest.of(0, limit));
        List<MarketCandle> ascending = new ArrayList<>(descending);
        Collections.reverse(ascending);
        return List.copyOf(ascending);
    }

    public static String normalizeSymbol(String symbol) {
        if (symbol == null || !symbol.matches("[A-Za-z0-9-]{3,30}")) {
            throw new IllegalArgumentException("올바른 symbol이 필요합니다.");
        }
        return symbol.toUpperCase(Locale.ROOT);
    }
}
