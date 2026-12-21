package com.bitcoinwatch.market.candle;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.bitcoinwatch.market.MarketDataProviderId;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface MarketCandleRepository extends JpaRepository<MarketCandle, Long> {

    Optional<MarketCandle> findByProviderAndSymbolAndTimeframeAndOpenTime(
            MarketDataProviderId provider, String symbol, CandleTimeframe timeframe, Instant openTime
    );

    List<MarketCandle> findByProviderAndSymbolAndTimeframeOrderByOpenTimeDesc(
            MarketDataProviderId provider, String symbol, CandleTimeframe timeframe, Pageable pageable
    );

    @Transactional(readOnly = true)
    @Query("""
            SELECT c FROM MarketCandle c WHERE c.provider = :provider AND c.symbol = :symbol
              AND c.timeframe = :timeframe AND c.openTime >= :from AND c.closeTime <= :through
              AND (c.closed = false OR c.source = :streamSource)
            ORDER BY c.openTime DESC
            """)
    List<MarketCandle> findPendingCloseVerification(@Param("provider") MarketDataProviderId provider,
            @Param("symbol") String symbol, @Param("timeframe") CandleTimeframe timeframe,
            @Param("from") Instant from, @Param("through") Instant through,
            @Param("streamSource") CandleSource streamSource, Pageable pageable);
}
