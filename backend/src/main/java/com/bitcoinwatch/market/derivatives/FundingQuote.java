package com.bitcoinwatch.market.derivatives;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Live exchange quote, never an actual payment or a reconstructed historical forecast. */
public record FundingQuote(String provider, Instant observedAt, Instant receivedAt, String source,
        BigDecimal rate, Instant nextFundingAt, Integer intervalMinutes) {
    public FundingQuote {
        if (!List.of("BINANCE_FUTURES", "BYBIT").contains(provider) || observedAt == null || receivedAt == null
                || source == null || source.isBlank() || source.length() > 512 || rate == null
                || rate.abs().compareTo(BigDecimal.ONE) > 0 || rate.toPlainString().length() > 128
                || observedAt.isAfter(receivedAt.plusSeconds(2)) || nextFundingAt == null
                || !nextFundingAt.isAfter(observedAt) || nextFundingAt.isAfter(observedAt.plusSeconds(172800))
                || intervalMinutes != null && (intervalMinutes < 1 || intervalMinutes > 1440))
            throw new IllegalArgumentException("Invalid live Funding quote");
    }
}
