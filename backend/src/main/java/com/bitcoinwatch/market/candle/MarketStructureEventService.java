package com.bitcoinwatch.market.candle;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.structure.SupportResistanceEventEngine;
import com.bitcoinwatch.analysis.structure.SupportResistanceResult;
import com.bitcoinwatch.market.MarketDataProviderId;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class MarketStructureEventService {
    public static final int HISTORY_LIMIT = 251;
    private static final Logger log = LoggerFactory.getLogger(MarketStructureEventService.class);
    private final MarketStructureEventStore store;

    public MarketStructureEventService(MarketStructureEventStore store) { this.store = store; }

    public SupportResistanceResult attach(SupportResistanceResult candidates, MarketDataProviderId provider,
            String symbol, CandleTimeframe timeframe, List<MarketCandle> input, Instant now) {
        boolean supported = provider == MarketDataProviderId.BINANCE_SPOT && symbol.equals("BTCUSDT")
                || provider == MarketDataProviderId.UPBIT && symbol.equals("KRW-BTC");
        if (!supported) return candidates.withEvents("UNSUPPORTED", List.of(), List.of("사건 장부는 BTC 두 현물 시장만 지원합니다."));
        List<SupportResistanceEventEngine.Candle> candles = input.stream()
                .skip(Math.max(0, input.size() - HISTORY_LIMIT))
                .filter(c -> c.isClosed() && !c.getCloseTime().isAfter(now) && !c.getReceivedAt().isAfter(now))
                .map(c -> new SupportResistanceEventEngine.Candle(new PriceBar(c.getOpenTime(), c.getOpenPrice(),
                        c.getHighPrice(), c.getLowPrice(), c.getClosePrice(), c.getBaseVolume()),
                        c.getCloseTime(), c.isClosed(), c.getReceivedAt())).toList();
        try {
            var events = store.evaluate(provider.name(), symbol, timeframe, candles, now);
            boolean continuous = candles.stream().allMatch(c -> c.closeTime().equals(timeframe.nextOpenTime(c.bar().openTime())));
            for (int index = 1; index < candles.size(); index++)
                continuous &= candles.get(index - 1).closeTime().equals(candles.get(index).bar().openTime());
            boolean eventProblem = events.stream().anyMatch(e -> !e.quality().equals("READY"));
            String quality = candles.size() < 6 ? "INSUFFICIENT_DATA"
                    : !continuous || eventProblem ? "PARTIAL" : "READY";
            return candidates.withEvents(quality, events, List.of(
                    continuous ? eventProblem ? "기록된 사건의 누락·정정 근거를 확인해야 합니다. 과거 기록을 정상 자료로 덮어쓰지 않습니다."
                            : "현재 분석창에서 마감된 캔들 사이의 시간 간격을 확인했습니다."
                            : "분석창에 봉 누락·시간 불일치가 있습니다. 누락 구간의 교차 시작·연속 확인을 보류하며 사건이 없었다고 단정하지 않습니다.",
                    "가까운 후보와 별도로 마감된 캔들 기준으로 기록한 사건입니다. 발생·자료 수신·첫 기록 시각을 구분하며 알림이나 매매 신호가 아닙니다.",
                    "최근 최대 251개 저장 봉으로 추적합니다. Pivot이 분석창 밖으로 이동한 만료는 시장 효력 소멸을 뜻하지 않습니다."));
        } catch (RuntimeException error) {
            // Candidates remain usable; never present unpersisted events as a successful ledger result.
            log.warn("Zone event ledger unavailable for {}/{}/{} ({})", provider, symbol, timeframe.code(), error.getClass().getSimpleName());
            return candidates.withEvents("ERROR", List.of(), List.of("사건 기록·조회에 실패했습니다. 후보는 표시하지만 이탈·돌파 사건을 정상 조회했다고 볼 수 없습니다."));
        }
    }
}
