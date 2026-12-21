package com.bitcoinwatch.market.candle;

import java.math.BigDecimal;
import java.time.Instant;

import com.bitcoinwatch.market.MarketDataProviderId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "market_candles", uniqueConstraints = @UniqueConstraint(
        name = "uk_market_candles_identity",
        columnNames = {"provider", "symbol", "timeframe", "open_time"}
))
public class MarketCandle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private MarketDataProviderId provider;

    @Column(nullable = false, length = 30)
    private String symbol;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CandleTimeframe timeframe;

    @Column(name = "open_time", nullable = false)
    private Instant openTime;

    @Column(name = "close_time", nullable = false)
    private Instant closeTime;

    @Column(name = "open_price", nullable = false, precision = 38, scale = 18)
    private BigDecimal openPrice;

    @Column(name = "high_price", nullable = false, precision = 38, scale = 18)
    private BigDecimal highPrice;

    @Column(name = "low_price", nullable = false, precision = 38, scale = 18)
    private BigDecimal lowPrice;

    @Column(name = "close_price", nullable = false, precision = 38, scale = 18)
    private BigDecimal closePrice;

    @Column(name = "base_volume", nullable = false, precision = 38, scale = 18)
    private BigDecimal baseVolume;

    @Column(name = "quote_volume", nullable = false, precision = 38, scale = 18)
    private BigDecimal quoteVolume;

    @Column(nullable = false)
    private boolean closed;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CandleSource source;

    @Column(name = "event_time", nullable = false)
    private Instant eventTime;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MarketCandle() {
    }

    static MarketCandle create(CandleData data, Instant now) {
        MarketCandle candle = new MarketCandle();
        candle.provider = data.provider();
        candle.symbol = data.symbol();
        candle.timeframe = data.timeframe();
        candle.openTime = data.openTime();
        candle.createdAt = now;
        candle.apply(data, now);
        return candle;
    }

    void apply(CandleData data, Instant now) {
        closeTime = data.closeTime();
        openPrice = data.openPrice();
        highPrice = data.highPrice();
        lowPrice = data.lowPrice();
        closePrice = data.closePrice();
        baseVolume = data.baseVolume();
        quoteVolume = data.quoteVolume();
        closed = closed || data.closed();
        source = data.source();
        eventTime = data.eventTime();
        receivedAt = data.receivedAt();
        updatedAt = now;
    }

    public Long getId() { return id; }
    public MarketDataProviderId getProvider() { return provider; }
    public String getSymbol() { return symbol; }
    public CandleTimeframe getTimeframe() { return timeframe; }
    public Instant getOpenTime() { return openTime; }
    public Instant getCloseTime() { return closeTime; }
    public BigDecimal getOpenPrice() { return openPrice; }
    public BigDecimal getHighPrice() { return highPrice; }
    public BigDecimal getLowPrice() { return lowPrice; }
    public BigDecimal getClosePrice() { return closePrice; }
    public BigDecimal getBaseVolume() { return baseVolume; }
    public BigDecimal getQuoteVolume() { return quoteVolume; }
    public boolean isClosed() { return closed; }
    public CandleSource getSource() { return source; }
    public Instant getEventTime() { return eventTime; }
    public Instant getReceivedAt() { return receivedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
