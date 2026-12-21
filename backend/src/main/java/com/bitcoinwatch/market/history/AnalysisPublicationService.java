package com.bitcoinwatch.market.history;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext.Inputs;
import com.bitcoinwatch.analysis.regime.CompositeRegimeEngine;
import com.bitcoinwatch.analysis.structure.SupportResistanceEvent;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.candle.CandleQueryService;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import com.bitcoinwatch.market.derivatives.DerivativesProperties;
import com.bitcoinwatch.market.derivatives.DerivativesService;
import com.bitcoinwatch.market.environment.EnvironmentProperties;
import com.bitcoinwatch.market.environment.EnvironmentService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/** One scheduled, durable public record. No viewer tracking, historical backfill, or external requests. */
@Service
public class AnalysisPublicationService {
    public static final String MARKET = "BINANCE_SPOT:BTCUSDT";
    private final AnalysisPublicationStore store;
    private final CandleQueryService candles;
    private final TrendStateEngine trend;
    private final CompositeRegimeEngine regime;
    private final EnvironmentService environment;
    private final DerivativesService derivatives;
    private final IndicatorDynamicsService dynamics;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private final Map<String, String> settings;
    private final TransactionTemplate transaction;

    public AnalysisPublicationService(AnalysisPublicationStore store, CandleQueryService candles, TrendStateEngine trend,
            CompositeRegimeEngine regime, EnvironmentService environment, DerivativesService derivatives,
            IndicatorDynamicsService dynamics, JdbcTemplate jdbc, ObjectMapper json, Clock marketDataClock,
            MarketDataProperties marketProperties, EnvironmentProperties environmentProperties,
            DerivativesProperties derivativesProperties, PlatformTransactionManager transactions) {
        this.store = store; this.candles = candles; this.trend = trend; this.regime = regime;
        this.environment = environment; this.derivatives = derivatives; this.dynamics = dynamics;
        this.jdbc = jdbc; this.json = json; this.clock = marketDataClock;
        transaction = new TransactionTemplate(transactions);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // Explicit whitelist: never serialize credentials, URLs, sessions, or complete configuration records.
        var values = new LinkedHashMap<String, String>();
        values.put("captureIntervalSeconds", "300");
        values.put("capturePolicy", "scheduled-current-only-v1");
        values.put("candlePolicy", "latest251-observed-inputs;closed250;4h,1d,1w");
        values.put("zonePolicy", "existing-ledger-only;12-per-scope;no-reconstruction");
        values.put("dynamicsAppliedToRegime", "false");
        values.put("marketEnabled", Boolean.toString(marketProperties.enabled()));
        values.put("environmentEnabled", Boolean.toString(environmentProperties.enabled()));
        values.put("macroEnabled", Boolean.toString(environmentProperties.fredEnabled()));
        values.put("marketStructureEnabled", Boolean.toString(environmentProperties.coingeckoEnabled()));
        values.put("onchainEnabled", Boolean.toString(environmentProperties.coinmetricsEnabled()));
        values.put("marketStructureCollection", environmentProperties.coingeckoDemoKey().isBlank() ? "KEYLESS_MANUAL" : "KEYED_SCHEDULED");
        values.put("derivativesEnabled", Boolean.toString(derivativesProperties.enabled()));
        values.put("binanceDerivativesEnabled", Boolean.toString(derivativesProperties.binanceEnabled()));
        values.put("bybitEnabled", Boolean.toString(derivativesProperties.bybitEnabled()));
        values.put("derivativesPollInterval", derivativesProperties.pollInterval().toString());
        values.put("derivativesStaleAfter", derivativesProperties.staleAfter().toString());
        settings = Map.copyOf(values);
    }

    public AnalysisPublication.Summary capture() {
        // PostgreSQL fixes its snapshot before a row-lock wait. Retry the WHOLE transaction, never a
        // statement in a failed transaction, if another publisher or a just-replaced cache wins the race.
        for (int attempt = 0; ; attempt++) {
            try { return transaction.execute(ignored -> captureInTransaction()); }
            catch (RuntimeException failure) {
                boolean retryable = failure instanceof org.springframework.dao.TransientDataAccessException
                        || failure instanceof org.springframework.dao.DuplicateKeyException
                        || failure instanceof IllegalStateException
                        && "Snapshot references unpersisted collection".equals(failure.getMessage());
                if (!retryable || attempt >= 2) throw failure;
            }
        }
    }

    private AnalysisPublication.Summary captureInTransaction() {
        store.acquirePublicationLock();
        Instant at = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var existing = store.findInSlot(MARKET, at);
        if (existing.isPresent()) {
            store.publication(existing.get().id()).orElseThrow(() -> new IllegalStateException("Publication disappeared"));
            return existing.get();
        }

        // Capture each cache once. Funding retains its raw snapshot even if collection swaps the live cache.
        var environmentInput = environment.contextAt(at);
        var derivativeInput = derivatives.captureAt(at);
        var candleVersions = new ArrayList<AnalysisPublication.CandleVersion>();
        Map<String, List<TrendStateEngine.Candle>> trendInput = new LinkedHashMap<>();
        for (var timeframe : List.of(CandleTimeframe.HOUR_4, CandleTimeframe.DAY_1, CandleTimeframe.WEEK_1)) {
            var retained = candles.latest(MarketDataProviderId.BINANCE_SPOT, "BTCUSDT", timeframe, 251).stream()
                    .filter(c -> !c.getReceivedAt().isAfter(at) && !c.getOpenTime().isAfter(at)).toList();
            var input = new ArrayList<TrendStateEngine.Candle>();
            for (var candle : retained) {
                var bar = new PriceBar(candle.getOpenTime(), candle.getOpenPrice(), candle.getHighPrice(),
                        candle.getLowPrice(), candle.getClosePrice(), candle.getBaseVolume());
                input.add(new TrendStateEngine.Candle(bar, candle.getCloseTime(), candle.isClosed(), candle.getReceivedAt()));
                candleVersions.add(store.candleVersion(timeframe.code(), candle.getId(), bar, candle.getCloseTime(),
                        candle.isClosed(), candle.getReceivedAt()));
            }
            trendInput.put(timeframe.code(), List.copyOf(input));
        }
        var context = regime.analyze(new Inputs(at, MARKET, trend.analyze(trendInput, at),
                derivativeInput.context(), environmentInput, false));
        var changes = dynamics.reportAt(at, environmentInput, derivativeInput.context(), derivativeInput.snapshots());
        return store.save(new AnalysisPublication.Draft(context, changes.report(), List.copyOf(candleVersions),
                captureZones(at), changes.observationIds(), settings, List.of(
                        "서버가 5분 간격으로 저장·공개한 공용 판단 기록입니다. 모든 실시간 화면 응답이나 개인 열람 기록은 아닙니다.",
                        "평가 시각은 실제 계산 기준, 발행 시각은 저장 트랜잭션에서 부여한 시각이며 커밋 성공 후 조회할 수 있습니다. 사용자에게 도착하거나 읽힌 시각이 아닙니다.",
                        "서버 중단 구간의 판단을 소급 생성하지 않습니다. 자료 보충 후 계산한 결과는 새 평가 시각의 기록입니다.",
                        "지표 변화·흐름은 설명 전용으로 종합 Regime 점수에 반영하지 않습니다. 당시 보류·오류도 그대로 보존합니다.",
                        "Zone은 기존 장부의 마지막 기록을 동결합니다. 이번 발행이 새 사건을 탐지하거나 모든 주기를 실시간 감시한 것은 아닙니다.",
                        "입력 봉 내용·관측 버전·설정을 보존하지만 실제 원천 공개시각과 모든 역사 정정은 알 수 없으므로 과거 투자 성능 검증 자료로 인증하지 않습니다."),
                derivativeInput.snapshots()));
    }

    private record Scope(String key, Instant evaluatedAt) { }
    private List<AnalysisPublication.ZoneLedger> captureZones(Instant at) {
        var scopes = jdbc.query("SELECT scope_key,evaluated_at FROM market_zone_event_scope ORDER BY scope_key",
                (r, i) -> new Scope(r.getString(1), r.getTimestamp(2) == null ? null : r.getTimestamp(2).toInstant()));
        var result = new ArrayList<AnalysisPublication.ZoneLedger>();
        for (var scope : scopes) {
            if (scope.evaluatedAt() == null || scope.evaluatedAt().isAfter(at)) {
                result.add(new AnalysisPublication.ZoneLedger(scope.key(), "NOT_EVALUATED", null, List.of(),
                        "이 평가 시각까지 확인된 장부 평가가 없습니다. 사건이 없었다는 뜻이 아닙니다."));
                continue;
            }
            var events = jdbc.query("SELECT payload_json FROM market_zone_event WHERE scope_key=? ORDER BY occurred_at DESC,id LIMIT 12",
                    (r, i) -> json.readValue(r.getString(1), SupportResistanceEvent.class), scope.key());
            boolean future = events.stream().anyMatch(event -> java.util.stream.Stream.of(event.occurredAt(), event.evidenceAvailableAt(),
                            event.firstDetectedAt(), event.evaluatedThrough()).anyMatch(time -> after(time, at))
                    || after(event.confirmedAt(), at) || after(event.invalidatedAt(), at) || after(event.expiredAt(), at));
            result.add(new AnalysisPublication.ZoneLedger(scope.key(), future ? "AS_OF_UNAVAILABLE" : "RECORDED",
                    scope.evaluatedAt(), future ? List.of() : events, future
                    ? "현재 장부에 평가 시각 이후의 상태가 있어 당시 사건 상태를 추측하지 않고 보류합니다."
                    : "기존 장부의 최근 최대 12건과 당시 상태입니다. 평가·자료 수신·발생 시각을 구별하며, 빈 목록은 사건 부재의 증명이 아닙니다."));
        }
        return List.copyOf(result);
    }
    private static boolean after(Instant value, Instant at) { return value != null && value.isAfter(at); }
}
