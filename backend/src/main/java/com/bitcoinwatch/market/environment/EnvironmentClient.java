package com.bitcoinwatch.market.environment;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class EnvironmentClient {
    private final HttpClient http;
    private final EnvironmentPayloadMapper mapper;
    private final EnvironmentProperties properties;
    private final Clock clock;
    public EnvironmentClient(HttpClient marketDataHttpClient, EnvironmentPayloadMapper mapper,
            EnvironmentProperties properties, Clock marketDataClock) {
        this.http = marketDataHttpClient; this.mapper = mapper; this.properties = properties; this.clock = marketDataClock;
    }
    public EnvironmentSnapshot fetch(String provider) throws IOException, InterruptedException {
        LocalDate from = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC).minusDays(35);
        if (provider.equals("FRED_VIX") || provider.equals("FRED_YIELD")) {
            return macro(provider, from);
        }
        if (provider.equals("COINGECKO")) {
            String body = get("https://api.coingecko.com/api/v3/global", true);
            return mapper.crypto(body, clock.instant());
        }
        if (provider.equals("COINMETRICS")) {
            String body = get("https://community-api.coinmetrics.io/v4/timeseries/asset-metrics?assets=btc"
                    + "&metrics=AdrActCnt,TxCnt,CapMVRVCur&frequency=1d&start_time=" + from + "&page_size=100", false);
            return mapper.onchain(body, clock.instant());
        }
        throw new IllegalArgumentException("Unknown provider");
    }
    /** Bounded history request, deliberately independent of the live snapshot cache. */
    public EnvironmentSnapshot fetchHistory(String provider, java.time.Instant from, java.time.Instant to) throws IOException, InterruptedException {
        if (!from.isBefore(to) || java.time.Duration.between(from, to).toDays() > 30 || to.isAfter(clock.instant()))
            throw new IllegalArgumentException("Invalid recovery range");
        if (provider.equals("COINMETRICS")) return mapper.onchain(get(
                "https://community-api.coinmetrics.io/v4/timeseries/asset-metrics?assets=btc"
                + "&metrics=AdrActCnt,TxCnt,CapMVRVCur&frequency=1d&start_time=" + from
                + "&end_time=" + to + "&end_inclusive=false&page_size=100", false), clock.instant());
        if (!provider.equals("FRED_VIX") && !provider.equals("FRED_YIELD"))
            throw new IllegalArgumentException("Historical endpoint unavailable");
        try {
            return provider.equals("FRED_VIX")
                    ? mapper.cboe(get("https://cdn.cboe.com/api/global/us_indices/daily_prices/VIX_History.csv", false), clock.instant())
                    : treasuryYear(from.atZone(ZoneOffset.UTC).getYear());
        } catch (IOException | RuntimeException primaryFailure) {
            return mapper.fred(provider, get("https://fred.stlouisfed.org/graph/fredgraph.csv?id="
                    + (provider.equals("FRED_VIX") ? "VIXCLS" : "DGS10")
                    + "&cosd=" + from.atZone(ZoneOffset.UTC).toLocalDate()
                    + "&coed=" + to.atZone(ZoneOffset.UTC).toLocalDate(), false), clock.instant());
        }
    }
    private EnvironmentSnapshot macro(String provider, LocalDate from) throws IOException, InterruptedException {
        // Logical collection IDs remain stable for existing configuration and independent caches.
        boolean vix = provider.equals("FRED_VIX");
        try {
            EnvironmentSnapshot primary;
            if (vix) {
                primary = mapper.cboe(get("https://cdn.cboe.com/api/global/us_indices/daily_prices/VIX_History.csv", false), clock.instant());
            } else {
                LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
                primary = treasuryYear(today.getYear());
                // At the year boundary the new feed can be empty (holidays or publication lag).
                if (!freshMacro(primary) && today.getDayOfYear() <= 8) primary = treasuryYear(today.getYear() - 1);
            }
            if (!freshMacro(primary)) throw new IOException("Primary macro data unavailable or stale");
            return primary;
        } catch (IOException | RuntimeException primaryFailure) {
            String code = vix ? "VIXCLS" : "DGS10";
            try {
                var fallback = mapper.fred(provider, get("https://fred.stlouisfed.org/graph/fredgraph.csv?id=" + code + "&cosd=" + from, false), clock.instant());
                if (!freshMacro(fallback)) throw new IOException("Fallback macro data unavailable or stale");
                return new EnvironmentSnapshot(fallback.provider(), fallback.receivedAt(), fallback.series(),
                        fallback.sourceProvider(), fallback.sourceUrl(), List.of(
                                (vix ? "Cboe" : "미국 재무부") + " 원천 조회 실패 또는 최신 유효 자료 부족으로 FRED 보조 자료를 사용합니다. 다음 정기 수집에서 원천을 다시 확인합니다."));
            } catch (IOException | RuntimeException fallbackFailure) {
                throw new IOException("Primary and fallback macro sources unavailable", fallbackFailure);
            }
        }
    }
    private EnvironmentSnapshot treasuryYear(int year) throws IOException, InterruptedException {
        return mapper.treasury(get("https://home.treasury.gov/resource-center/data-chart-center/interest-rates/pages/xml"
                + "?data=daily_treasury_yield_curve&field_tdr_date_value=" + year, false), clock.instant());
    }
    private boolean freshMacro(EnvironmentSnapshot snapshot) {
        var now = clock.instant();
        return snapshot.series().values().stream().flatMap(List::stream)
                .anyMatch(point -> !point.end().isAfter(snapshot.receivedAt()) && !point.end().isAfter(now)
                        && !point.end().plus(Duration.ofDays(7)).isBefore(now));
    }
    String get(String uri, boolean keyed) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create(uri)).timeout(Duration.ofSeconds(20))
                .header("User-Agent", "BTC-Watch-2028/0.1").GET();
        if (keyed && !properties.coingeckoDemoKey().isBlank()) request.header("x-cg-demo-api-key", properties.coingeckoDemoKey());
        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
        return response.body();
    }
}
