package com.bitcoinwatch.analysis.backtest;

import com.bitcoinwatch.analysis.backtest.AltBacktestHistoryStore.Range;
import com.bitcoinwatch.analysis.timing.TimingEngine;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.candle.CandleData;
import com.bitcoinwatch.market.candle.CandleSource;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import com.bitcoinwatch.market.candle.WatchlistDailyClient;
import com.bitcoinwatch.watchlist.WatchlistCatalog;
import com.bitcoinwatch.watchlist.WatchlistMarketClient;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

/** Called on the bounded backtest worker after membership checks. Never starts an unbounded collector. */
@Service
public class AltBacktestHistoryService {
    public static final int MAX_CANDLES = 12_000;
    private static final int PAGE_SIZE = 200;
    private static final Instant EARLIEST = Instant.parse("2017-01-01T00:00:00Z");
    private final AltBacktestHistoryStore store;
    private final WatchlistDailyClient candles;
    private final WatchlistMarketClient markets;
    private final MarketDataProperties settings;
    private final Clock clock;
    private final int maxPages;
    private final Duration maxDuration;
    @Autowired
    public AltBacktestHistoryService(AltBacktestHistoryStore store, WatchlistDailyClient candles, WatchlistMarketClient markets,
            MarketDataProperties settings, Clock marketDataClock) {
        this(store, candles, markets, settings, marketDataClock, 80, Duration.ofMinutes(3));
    }
    AltBacktestHistoryService(AltBacktestHistoryStore store, WatchlistDailyClient candles, WatchlistMarketClient markets,
            MarketDataProperties settings, Clock clock, int maxPages, Duration maxDuration) {
        this.store = store; this.candles = candles; this.markets = markets; this.settings = settings;
        this.clock = clock; this.maxPages = maxPages; this.maxDuration = maxDuration;
    }
    public record RangeProgress(String timeframe, Instant from, Instant through, Instant cursorBefore, String status, int candles, int expectedIntervals) { }
    public record Progress(String status, int completedRanges, int totalRanges, int fetchedPages, int storedCandles,
            List<RangeProgress> ranges, List<String> notes) { }
    public record Prepared(Map<String, List<TimingEngine.Bar>> series, Progress progress, Instant asOf) { }

    /** Run this before creating a job so an overlarge request is rejected, never silently shortened by LIMIT. */
    public void validateRequest(BacktestEngine.Request request, Instant at) { plan(request, at); }
    List<Range> plan(BacktestEngine.Request request, Instant at) {
        request.validate(at);
        var market = WatchlistCatalog.find(request.provider(), request.symbol());
        if (market.asset().equals("BTC")) throw new IllegalArgumentException("BTC 과거 자료는 기존 BTC 분석 경로에서 확인해 주세요.");
        Instant until = request.through().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        if (until.isAfter(at)) until = at;
        var result = new ArrayList<Range>();
        for (String code : List.of(request.timeframe(), request.timeframe().equals("4h") ? "1d" : "1w").stream().distinct().toList()) {
            var tf = CandleTimeframe.fromCode(code);
            Instant from = tf.floorOpenTime(request.from().atStartOfDay(ZoneOffset.UTC).toInstant());
            for (int index = 0; index < 250; index++) from = tf.previousOpenTime(from);
            Instant floor = tf.floorOpenTime(EARLIEST);
            if (floor.isBefore(EARLIEST)) floor = tf.nextOpenTime(floor);
            if (from.isBefore(floor)) from = floor;
            Instant through = tf.floorOpenTime(until);
            if (through.isBefore(from)) through = from;
            long expected = tf.intervalsBetween(from, through);
            if (expected < 1) throw new IllegalArgumentException(code + "의 요청 범위에 2017년 이후 마감된 봉이 없어요. 종료 날짜 또는 주기를 변경해 주세요.");
            if (expected > MAX_CANDLES) throw new IllegalArgumentException(code + "의 준비 봉 250개를 포함한 요청 범위가 최대 12,000개를 넘어요. 시작 날짜를 늦추거나 더 긴 주기를 선택해 주세요. 기간을 자동으로 잘라 계산하지 않아요.");
            result.add(new Range(request.provider(), request.symbol(), code, from, through));
        }
        return List.copyOf(result);
    }

    public Prepared prepare(BacktestEngine.Request request, Instant requestedAt, Consumer<Progress> onProgress) {
        var ranges = plan(request, requestedAt);
        var notes = new ArrayList<>(List.of(
                "선택 주기와 같은 종목의 상위 주기에 각각 준비 봉 250개를 요청해요. 2017년 이전 자료는 요청하지 않으며 주기별 최대 12,000개 범위를 자동으로 자르지 않아요.",
                "조회 완료는 모든 봉의 존재나 연속성을 보장하지 않아요. 상장 전·무체결 구간의 없는 봉을 만들지 않으며 실제 자료 충분성은 백테스트 결과에서 확인해요.",
                "보관본의 실제 최초 수신 시각과 원소수값을 유지해요. 과거 당시 수신한 자료를 재현하는 검증이 아니고, 저장된 같은 봉의 값이 달라지면 자동 덮어쓰지 않아요.",
                "페이지 수는 이 요청 범위에 보관한 누적 성공 페이지 수예요. 다시 실행해 이어 받은 경우 앞서 성공한 페이지도 포함해요."));
        ranges.forEach(store::initialize);
        if (!settings.enabled()) return stopped("DISABLED", ranges, notes, "시장 자료 수집이 꺼져 있어 과거 수집과 계산을 시작하지 않았어요.", onProgress);
        var market = WatchlistCatalog.find(request.provider(), request.symbol());
        Range active = null;
        int fetched = 0;
        long deadline = System.nanoTime() + maxDuration.toNanos();
        try {
            String listing = listingStatus(market);
            if (!listing.equals("READY")) return stopped(listing, ranges, notes,
                    listing.equals("NOT_LISTED") ? "현재 지원하는 현물 종목으로 확인되지 않아 과거 비교를 보류해요." : "거래 유의 종목이어서 과거 비교를 보류해요.", onProgress);
            publish(progress("COLLECTING", ranges, notes), onProgress);
            for (var range : ranges) {
                active = range;
                var tf = CandleTimeframe.fromCode(range.timeframe());
                var checkpoint = store.checkpoint(range);
                Instant before = checkpoint.cursorBefore();
                while (before.isAfter(range.from())) {
                    if (Thread.currentThread().isInterrupted() || fetched >= maxPages || System.nanoTime() > deadline) {
                        store.state(range, "PAUSED", "BOUNDED_COLLECTION");
                        return stopped("PAUSED", ranges, notes, "한 번의 수집은 최대 " + maxPages + "페이지·" + maxDuration.toSeconds() + "초로 제한해요. 성공한 범위는 보관했으며 같은 요청을 다시 실행하면 남은 범위를 이어서 확인해요.", onProgress);
                    }
                    Instant from = before;
                    for (int index = 0; index < PAGE_SIZE && from.isAfter(range.from()); index++) from = tf.previousOpenTime(from);
                    if (store.scanned(range, from, before)) {
                        store.savePage(range, before, from, List.of(), false, from.equals(range.from()) ? "READY" : "COLLECTING");
                    } else {
                        listing = listingStatus(market);
                        if (!listing.equals("READY")) return stopped(listing, ranges, notes, "수집 중 현재 상장·거래 유의 상태가 바뀌어 보류했어요. 저장한 범위는 유지해요.", onProgress);
                        var response = candles.backtestPage(market.provider(), market.symbol(), tf, from, before);
                        fetched++;
                        var page = validatePage(response, market, tf, from, before, clock.instant());
                        boolean exhausted = market.provider() == MarketDataProviderId.UPBIT && response.isEmpty();
                        Instant next = exhausted ? range.from() : from;
                        store.savePage(range, before, next, page, true, exhausted ? "SOURCE_EXHAUSTED" : next.equals(range.from()) ? "READY" : "COLLECTING");
                        if (exhausted) notes.add(range.timeframe() + " · " + before + " 이전 자료가 원천 응답에 없어 이전 범위 조회를 종료했어요. 상장 시각을 추정하거나 없는 봉을 만들지 않아요.");
                    }
                    Instant next = store.checkpoint(range).cursorBefore();
                    if (!next.isBefore(before)) throw new IllegalStateException("History cursor made no progress");
                    before = next;
                    publish(progress("COLLECTING", ranges, notes), onProgress);
                }
                if (!store.checkpoint(range).status().equals("SOURCE_EXHAUSTED")) store.state(range, "READY", null);
            }
            Instant asOf = clock.instant();
            var series = new LinkedHashMap<String, List<TimingEngine.Bar>>();
            for (var range : ranges) series.put(range.timeframe(), List.copyOf(store.load(range, asOf)));
            var completed = progress("READY", ranges, notes);
            publish(completed, onProgress);
            return new Prepared(Map.copyOf(series), completed, asOf);
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            if (active != null) store.state(active, "SOURCE_UNAVAILABLE", "PAGE_FAILED");
            return stopped("SOURCE_UNAVAILABLE", ranges, notes,
                    "과거 자료의 통신·형식·중복·수신 시각 또는 보관본 일치 확인에 실패했어요. 실패 페이지는 완료 처리하지 않고 성공한 범위만 보관했어요. 잠시 후 같은 요청을 다시 실행해 주세요.", onProgress);
        }
    }

    private String listingStatus(WatchlistCatalog.Market market) throws Exception {
        var listing = markets.listings(market.provider());
        Instant at = clock.instant();
        if (listing.checkedAt() == null || listing.checkedAt().isAfter(at) || !listing.checkedAt().plusSeconds(1800).isAfter(at))
            throw new IllegalStateException("Listing observation is not current");
        return !listing.symbols().contains(market.symbol()) ? "NOT_LISTED" : listing.cautions().contains(market.symbol()) ? "CAUTION" : "READY";
    }
    List<CandleData> validatePage(List<CandleData> response, WatchlistCatalog.Market market, CandleTimeframe tf,
            Instant from, Instant through, Instant asOf) {
        if (response == null || response.size() > tf.intervalsBetween(from, through)) throw new IllegalStateException("Page exceeds its requested size");
        var seen = new HashSet<Instant>();
        var page = new ArrayList<CandleData>();
        for (var candle : response) {
            if (candle == null || candle.provider() != market.provider() || !candle.symbol().equals(market.symbol()) || candle.timeframe() != tf
                    || !seen.add(candle.openTime()) || !tf.floorOpenTime(candle.openTime()).equals(candle.openTime())
                    || !tf.nextOpenTime(candle.openTime()).equals(candle.closeTime()) || !candle.closed()
                    || candle.closeTime().isAfter(through) || candle.receivedAt().isAfter(asOf) || candle.eventTime().isAfter(asOf)
                    || candle.source() != CandleSource.REST || candle.eventTime().isAfter(candle.receivedAt()) || candle.eventTime().isBefore(candle.openTime())
                    || !validNumber(candle.openPrice(), false) || !validNumber(candle.highPrice(), false) || !validNumber(candle.lowPrice(), false)
                    || !validNumber(candle.closePrice(), false) || !validNumber(candle.baseVolume(), true) || !validNumber(candle.quoteVolume(), true))
                throw new IllegalStateException("Invalid historical candle page");
            if (candle.openTime().isBefore(from)) {
                if (market.provider() != MarketDataProviderId.UPBIT) throw new IllegalStateException("Unexpected Binance interval");
                continue; // Upbit may return older no-trade substitutes; never move these into the requested window.
            }
            page.add(candle);
        }
        page.sort(Comparator.comparing(CandleData::openTime));
        return List.copyOf(page);
    }
    private boolean validNumber(BigDecimal value, boolean zeroAllowed) {
        return value != null && (zeroAllowed ? value.signum() >= 0 : value.signum() > 0) && value.precision() <= 60
                && value.scale() >= -20 && value.scale() <= 40 && Double.isFinite(value.doubleValue());
    }
    private Prepared stopped(String status, List<Range> ranges, List<String> notes, String reason, Consumer<Progress> observer) {
        notes.add(reason);
        var progress = progress(status, ranges, notes);
        publish(progress, observer);
        return new Prepared(Map.of(), progress, clock.instant());
    }
    private Progress progress(String status, List<Range> ranges, List<String> notes) {
        Instant at = clock.instant();
        int done = 0, pages = 0, candles = 0;
        var details = new ArrayList<RangeProgress>();
        for (var range : ranges) {
            var checkpoint = store.checkpoint(range);
            int count = store.count(range, at);
            boolean complete = checkpoint.cursorBefore().equals(range.from());
            if (complete) done++;
            pages += checkpoint.fetchedPages(); candles += count;
            details.add(new RangeProgress(range.timeframe(), range.from(), range.through(), checkpoint.cursorBefore(), checkpoint.status(), count,
                    (int) CandleTimeframe.fromCode(range.timeframe()).intervalsBetween(range.from(), range.through())));
        }
        return new Progress(status, done, ranges.size(), pages, candles, List.copyOf(details), List.copyOf(notes));
    }
    private void publish(Progress progress, Consumer<Progress> observer) { if (observer != null) observer.accept(progress); }
}
