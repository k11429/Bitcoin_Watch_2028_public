package com.bitcoinwatch.analysis.signal;

import com.bitcoinwatch.watchlist.WatchlistCatalog;
import com.bitcoinwatch.watchlist.WatchlistMarketService;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Explicit, uncalibrated spot research guards. Turnover is not order-book liquidity. */
@Component
public class AltSignalPolicy {
    private final TechnicalIndicatorEngine indicators;
    public AltSignalPolicy(TechnicalIndicatorEngine indicators) { this.indicators = indicators; }
    public SignalEngine.Result apply(SignalEngine.Result base, WatchlistCatalog.Market market, List<SignalEngine.Bar> bars,
            WatchlistMarketService.View source, WatchlistMarketService.View benchmark, String historyStatus, boolean caution) {
        var limits = new ArrayList<>(base.limitations());
        var explainedLimits = new ArrayList<SignalExplanation.ScoreLimit>(base.explanation() == null ? List.of() : base.explanation().scoreLimits());
        var notes = new ArrayList<>(base.notes());
        notes.add("시장 위험·확보율은 BTC 종합 시장환경이에요. 이 알트의 Funding·OI·뉴스를 분석한 값이 아니에요.");
        notes.add("BTC와 같은 기술 조건을 재사용한 미검증 현물 규칙이에요. 종목별 백테스트·확률 보정은 아직 없어요.");
        notes.add("BTC 대비 7일 성과는 점수를 더하지 않고 상한에만 반영해요. 거래대금은 호가 깊이·슬리피지를 대신하지 못해요.");
        boolean held = base.score() == null || !"READY".equals(historyStatus) || !"READY".equals(source.status());
        if (!"READY".equals(historyStatus) || !"READY".equals(source.status())) {
            limits.add("이 종목의 최신 거래 지원·시세·4시간 자료를 확인 중이거나 원천 조회가 실패해 최종 점수를 보류해요.");
            explainedLimits.add(SignalExplanation.limit("ALT_SOURCE_UNAVAILABLE", "선택 종목 자료 확인 대기", null,
                    "4시간 이력 " + historyStatus + " · 시세 상태 " + source.status(), "이력·시세 상태 모두 READY 필요", limits.getLast()));
        }
        if (Set.of("USDT", "USDC", "DAI", "TUSD", "FDUSD", "USDD", "USDE", "USD1", "PYUSD", "USDP", "EUR", "EURI").contains(market.asset())) {
            held = true; limits.add("가격 연동형 자산으로 분류한 종목은 이 추세 Signal의 대상에서 제외해요. 관심목록 등록·시세 조회는 가능해요.");
            explainedLimits.add(SignalExplanation.limit("ALT_STABLE_ASSET", "가격 연동형 자산 제외", null, "자산 " + market.asset(), "규칙에 등록된 가격 연동형 자산은 계산 대상 제외", limits.getLast()));
        }
        if (caution) {
            held = true; limits.add("거래소 유의 종목으로 확인되어 최종 Signal을 보류해요.");
            explainedLimits.add(SignalExplanation.limit("ALT_EXCHANGE_CAUTION", "거래소 유의 종목", null, "거래소 유의 표시 있음", "거래소 유의 종목은 최종 점수 보류", limits.getLast()));
        }
        int cap = 100;
        var relative = source.sevenDays();
        if (!"BTC".equals(market.asset())) {
            if (!"READY".equals(relative.status()) || relative.relativePercent() == null) {
                cap = 59; limits.add("BTC 대비 7일 상대 성과 부족: 최대 59점.");
                explainedLimits.add(SignalExplanation.limit("ALT_RELATIVE_UNAVAILABLE", "BTC 대비 성과 자료 미확보", 59,
                        "7일 비교 상태 " + relative.status() + " · 상대 성과 " + SignalExplanationFactory.number(relative.relativePercent()) + "%",
                        "7일 상대 성과 상태가 READY가 아니거나 값이 없으면 최대 59점", limits.getLast()));
            } else if (relative.relativePercent().signum() <= 0) {
                cap = 69; limits.add("BTC 대비 7일 성과가 0% 이하: 최대 69점.");
                explainedLimits.add(SignalExplanation.limit("ALT_RELATIVE_WEAK", "BTC 대비 성과 우위 미확인", 69,
                        "BTC 대비 7일 상대 성과 " + SignalExplanationFactory.number(relative.relativePercent()) + "%", "7일 상대 성과 ≤ 0%이면 최대 69점",
                        "종목과 같은 거래소·기준 통화의 BTC를 비교해요. 성과 우위 없음은 절대 수익률 하락과 같지 않아요."));
            }
        }
        var amount = source.quote() == null ? null : source.quote().quoteVolume24h();
        var btcAmount = benchmark.quote() == null ? null : benchmark.quote().quoteVolume24h();
        if (!"READY".equals(benchmark.status()) || amount == null || btcAmount == null || btcAmount.signum() <= 0) {
            cap = Math.min(cap, 59); limits.add("같은 거래소·통화의 24시간 거래대금 비교 자료 부족: 최대 59점.");
            explainedLimits.add(SignalExplanation.limit("ALT_TURNOVER_UNAVAILABLE", "거래대금 비교 자료 미확보", 59,
                    "종목 거래대금 " + SignalExplanationFactory.number(amount) + " · BTC 거래대금 " + SignalExplanationFactory.number(btcAmount) + " · BTC 상태 " + benchmark.status(),
                    "BTC 시세 READY·종목 거래대금·양수 BTC 거래대금이 필요, 미확보 시 최대 59점", limits.getLast()));
        } else if (amount.compareTo(btcAmount.multiply(new BigDecimal("0.001"))) < 0) {
            cap = Math.min(cap, 59); limits.add("24시간 거래대금이 같은 거래소 BTC의 0.1% 미만: 최대 59점. 검증 전 상대 거래대금 기준이에요.");
            explainedLimits.add(SignalExplanation.limit("ALT_TURNOVER_LOW", "상대 거래대금 낮음", 59,
                    "종목 " + SignalExplanationFactory.number(amount) + " · BTC " + SignalExplanationFactory.number(btcAmount)
                            + " · BTC 대비 " + SignalExplanationFactory.number(amount.divide(btcAmount, MathContext.DECIMAL128).multiply(BigDecimal.valueOf(100))) + "%",
                    "같은 거래소·통화의 24시간 거래대금이 BTC의 0.1% 미만이면 최대 59점", "거래대금은 주문 호가 깊이·체결 가능성·슬리피지를 보장하지 않는 미검증 참고 기준이에요."));
        }
        if (base.technicalSubtotal() != null && bars.size() >= 200) {
            var prices = bars.stream().filter(b -> b.closed() && !b.closeTime().isAfter(base.asOf()) && !b.receivedAt().isAfter(base.asOf()))
                    .map(SignalEngine.Bar::prices).sorted(java.util.Comparator.comparing(com.bitcoinwatch.analysis.PriceBar::openTime)).toList();
            if (prices.size() >= 200) {
                var ta = indicators.calculate(prices.subList(prices.size() - 200, prices.size()));
                if (ta.atr14() != null && ta.atr14().divide(prices.getLast().close(), MathContext.DECIMAL64).compareTo(new BigDecimal("0.10")) >= 0) {
                    cap = Math.min(cap, 59); limits.add("4시간 ATR / 종가가 10% 이상: 큰 변동폭으로 최대 59점. 검증 전 임계값이에요.");
                    explainedLimits.add(SignalExplanation.limit("ALT_ATR_HIGH", "종목 변동폭 큼", 59,
                            "ATR14 " + SignalExplanationFactory.number(ta.atr14()) + " · 종가 " + SignalExplanationFactory.number(prices.getLast().close())
                                    + " · ATR/종가 " + SignalExplanationFactory.number(ta.atr14().divide(prices.getLast().close(), MathContext.DECIMAL64).multiply(BigDecimal.valueOf(100))) + "%",
                            "4시간 ATR14 ÷ 종가 ≥ 10%이면 최대 59점", "선택 종목 마감봉 200개로 계산한 변동폭이며 검증 전 임계값이에요."));
                }
            }
        }
        Integer score = held ? null : Math.min(base.score(), cap);
        String state = held ? "HELD" : "RISK".equals(base.state()) ? "RISK" : score >= 70 ? "INTEREST" : "WATCH";
        String hash = SignalEngine.hash(SignalEngine.SPOT_VERSION + base.inputHash() + source + benchmark + historyStatus + caution);
        var explanation = base.explanation() == null ? null : base.explanation().withLimits(explainedLimits, base.technicalSubtotal(), score,
                Math.min(base.explanation().scoreCeiling() == null ? 100 : base.explanation().scoreCeiling(), cap));
        return new SignalEngine.Result(SignalEngine.SPOT_VERSION, base.mode(), market.key(), "4h", base.asOf(), hash, base.regimeSnapshotId(),
                state, score, base.technicalSubtotal(), held ? "INSUFFICIENT_DATA" : cap < 100 ? "PARTIAL" : base.quality(),
                base.regimeCoveragePercent(), base.regimeRisk(), base.candleThrough(), base.candleCount(), base.evidence(), List.copyOf(limits), List.copyOf(notes), explanation);
    }
}
