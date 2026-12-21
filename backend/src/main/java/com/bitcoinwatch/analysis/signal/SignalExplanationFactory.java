package com.bitcoinwatch.analysis.signal;

import static com.bitcoinwatch.analysis.regime.CompositeRegimeEngine.*;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext;
import com.bitcoinwatch.market.derivatives.DerivativesContext.ProviderContext;
import com.bitcoinwatch.market.environment.EnvironmentContext.Metric;
import com.bitcoinwatch.analysis.signal.SignalExplanation.*;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Reads retained inputs only. Eligibility is the Composite engine's exact shared predicate. */
final class SignalExplanationFactory {
    private SignalExplanationFactory() { }

    static SignalExplanation snapshot(CompositeRegimeContext regime) {
        var areas = new ArrayList<CoverageArea>();
        var risks = new ArrayList<Item>();
        for (var area : regime.areas()) {
            var items = new ArrayList<Item>();
            if (regime.inputs() == null) {
                items.add(new Item(area.id() + ":UNAVAILABLE", "원본 입력 상세 없음", "UNAVAILABLE", "저장된 영역 확보율 " + area.coveragePercent() + "%",
                        "같은 종합 판단의 원본 입력으로만 설명", "이전 결과의 요약만 있어 어떤 항목이 빠졌는지 특정하지 않아요. 새 분석에서 확인하세요.", null, null));
            } else switch (area.id()) {
                case "TREND" -> trendItems(regime, items);
                case "DERIVATIVES" -> derivativeItems(regime, items, risks);
                case "MACRO" -> metricItems(regime, List.of("VIX", "YIELD_10Y"), items, risks);
                case "CRYPTO" -> metricItems(regime, List.of("BTC_DOMINANCE", "ETH_DOMINANCE", "MARKET_CAP", "VOLUME_24H"), items, risks);
                case "ONCHAIN" -> metricItems(regime, List.of("MVRV", "ACTIVE_ADDRESSES", "TRANSACTIONS"), items, risks);
                default -> items.add(new Item(area.id(), area.label(), "UNAVAILABLE", "원본 설명 미지원", "해당 영역의 저장된 확보율만 표시", area.summary(), null, null));
            }
            areas.add(new CoverageArea(area.id(), area.label(), area.quality(), area.coveragePercent(), 20, List.copyOf(items)));
        }
        if (regime.inputs() == null || regime.areas().isEmpty()) risks.add(new Item("RISK:UNAVAILABLE", "위험 원본 상세 없음", "UNAVAILABLE",
                "저장된 위험 상태 " + regime.risk(), "같은 Snapshot의 검증된 관측만 표시", "요약 위험 상태만 남아 있어 특정 VIX·Funding·OI 경고를 추측하지 않아요.", null, null));
        return new SignalExplanation(SignalExplanation.VERSION, regime.asOf(), regime.snapshotId(), List.copyOf(areas), List.copyOf(risks),
                List.of(), null, null, List.of(
                "위험 경고는 검증된 거시·파생 경고 중 가장 높은 수준이며 경고 개수를 더하지 않아요. 위험 주의·높음이면 기술 점수와 무관하게 위험 경고 상태예요.",
                "근거 확보율은 가격 추세·파생환경·거시경제·시장 구조·온체인 5개 영역의 확보율 합계를 5로 나눈 뒤 소수점 아래를 버려요. 각 영역 비중은 20%이며 정확도·안전도·상승 확률이 아니에요.",
                "파생환경은 Binance 가격·OI, Binance Funding, Bybit 가격·OI, Bybit Funding의 4개 묶음이 각각 25%예요. 거시는 2개씩 50%, 시장 구조는 4개씩 25%, 온체인은 3개 중 유효 개수×100÷3의 정수값이에요. 추세는 원래 주기별 확보율을 사용해요.",
                "검색 관심도·ETF·실제 청산 데이터는 현재 확보율 분모에 없어요. 미확보 근거는 정상 또는 위험 해제로 보지 않아요.",
                "최종 점수는 기술 조건 소계와 적용 상한 중 작은 값이에요. 여러 제한을 차례로 빼는 방식이 아니며 같은 최저 상한은 공동 제한이에요. 보류 시에는 최종 점수·상한·감점 값을 만들지 않아요.",
                "설명은 화면 점수와 동일한 계산 시각·종합 Snapshot에 고정돼 있어요. 팝업을 열 때 더 새로운 시장 자료로 바꾸지 않아요."));
    }

    private static void trendItems(CompositeRegimeContext r, List<Item> out) {
        var trend = r.inputs().trend();
        boolean eligible = usableTrend(trend, r.asOf());
        for (String id : List.of("4h", "1d", "1w")) {
            var matches = trend.timeframes().stream().filter(t -> t.timeframe().equals(id)).toList();
            if (matches.size() != 1) { out.add(missing("TREND:" + id, id + " 가격 추세", matches.size(), "각 주기 1개·200개 이상 마감봉·유효 시각 필요")); continue; }
            var t = matches.getFirst();
            var period = Duration.ofHours(id.equals("4h") ? 4 : id.equals("1d") ? 24 : 168);
            String issue = !Set.of("READY", "PARTIAL").contains(t.status()) ? "주기 자료 상태 " + t.status()
                    : t.score() == null ? "주기 점수 없음" : t.candleCount() < 200 ? "마감봉 200개 미만"
                    : !known(t.asOf(), r.asOf()) || !known(t.receivedAt(), r.asOf()) ? "관측·수신 시각이 없거나 평가 시각보다 미래"
                    : t.asOf().plus(period).plus(Duration.ofMinutes(30)).isBefore(r.asOf()) ? "허용 최신성(한 주기 + 30분) 초과"
                    : !eligible ? "다른 필수 주기 또는 종합 추세의 상태·점수·마감 정책이 유효하지 않아 가격 추세 영역 전체 미확보" : "반영 가능";
            out.add(new Item("TREND:" + id, id + " 가격 추세", eligible ? "ELIGIBLE" : "EXCLUDED",
                    "상태 " + t.status() + " · 마감봉 " + t.candleCount() + "개 · 확보율 " + t.coveragePercent() + "% · 주기 비중 " + t.weight() + "%",
                    "4시간·일간·주간 각 1개, 200개 이상 마감봉, 유효 점수·마감 정책·최신성 필요",
                    issue + ". 종합 추세 상태 " + trend.quality() + " · 마감 정책 " + trend.candlePolicy() + ". 세 주기 비중은 5개 영역의 각 20% 비중과 달라요."
                            + (t.warnings().isEmpty() ? "" : " · 주기 안내: " + String.join(" / ", t.warnings())), t.asOf(), t.receivedAt()));
            for (var contribution : t.contributions()) {
                if (contribution.points() != null) continue;
                out.add(new Item("TREND:" + id + ":CONTRIBUTION:" + contribution.id(), id + " " + contribution.label(), "EXCLUDED",
                        "기여 점수 미확인 · 참고값 " + number(contribution.value()) + " " + contribution.unit(),
                        "이 근거의 주기 내 확보율 비중 " + (contribution.maximumPoints() * 2) + "% · 해당 주기의 추세 영역 비중 " + t.weight() + "%",
                        "기여 점수가 없어 주기 확보율에서 빠졌어요. 0점 조건과 달라요. " + contribution.explanation(), t.asOf(), t.receivedAt()));
            }
        }
    }

    private static void derivativeItems(CompositeRegimeContext r, List<Item> out, List<Item> risks) {
        for (String id : List.of("BINANCE_FUTURES", "BYBIT")) {
            var matches = r.inputs().derivatives().providers().stream().filter(p -> p.provider().equals(id)).toList();
            String providerLabel = id.equals("BYBIT") ? "Bybit" : "Binance Futures";
            if (matches.size() != 1) {
                for (var kind : List.of("PRICE_OI", "FUNDING")) out.add(missing("DERIVATIVES:" + id + ":" + kind,
                        providerLabel + (kind.equals("FUNDING") ? " Funding" : " 가격·OI"), matches.size(), "각 거래소 유일한 자료 1개 필요 · 묶음별 파생 확보율 25%"));
                continue;
            }
            var p = matches.getFirst();
            boolean price = usablePriceOi(p, r.asOf()), funding = usableFunding(p, r.asOf());
            var m = p.metrics();
            out.add(new Item("DERIVATIVES:" + id + ":PRICE_OI", providerLabel + " 가격·OI", price ? "ELIGIBLE" : "EXCLUDED",
                    m == null ? "계산값 없음" : "1시간 가격 변화 " + number(m.priceChangePercent()) + "% · OI 변화 " + number(m.openInterestChangePercent()) + "%",
                    "1시간 비교 구간·가격/OI 변화율, 수신 3분 이내·구간 종료 15분 이내, 품질 READY 필요 · 파생 확보율 25%",
                    derivativeIssue(p, r.asOf(), false) + source(p.source()) + " · 가격·OI 품질 " + p.priceOiQuality(), m == null ? null : m.windowEnd(), p.receivedAt()));
            out.add(new Item("DERIVATIVES:" + id + ":FUNDING", providerLabel + " Funding", funding ? "ELIGIBLE" : "EXCLUDED",
                    m == null ? "계산값 없음" : "8시간 환산 " + number(m.fundingRate8hPercent()) + "% · 원천 요율 " + number(m.fundingRatePercent()) + "% · 정산 주기 " + number(m.fundingIntervalHours()) + "시간",
                    "원천 정산 주기 1~24시간·8시간 환산율, 수신 3분 이내·정산 주기+30분 이내, 품질 READY 필요 · 파생 확보율 25%",
                    derivativeIssue(p, r.asOf(), true) + source(p.source()) + " · Funding 품질 " + p.fundingQuality()
                            + (p.warnings().isEmpty() ? "" : " · 원천 안내: " + String.join(" / ", p.warnings())), m == null ? null : m.fundingAt(), p.receivedAt()));
            var seen = new java.util.HashSet<String>();
            for (var signal : p.riskSignals()) {
                int level = validatedRiskLevel(p, signal, r.asOf());
                if (level == 0 || !seen.add(signal.code())) continue;
                risks.add(new Item("DERIVATIVES:" + id + ":" + signal.code(), providerLabel + " " + riskLabel(signal.code()), level == 2 ? "HIGH" : "CAUTION",
                        riskObserved(p, signal.code()),
                        riskCriterion(signal.code()), "원천 코드의 위험 등급을 그대로 믿지 않고 유효한 자료·실제 임계값을 재확인했어요." + source(p.source())
                                + (signal.code().equals("DELEVERAGING") ? " · OI 감소는 실제 청산 발생을 확정하지 않아요." : ""), signal.observedAt(), p.receivedAt()));
            }
        }
    }

    private static String derivativeIssue(ProviderContext p, Instant at, boolean funding) {
        if (funding ? usableFunding(p, at) : usablePriceOi(p, at)) return "반영 가능";
        if (!Set.of("READY", "PARTIAL").contains(p.status())) return "미반영: 원천 상태 " + p.status();
        if (!"BTCUSDT".equals(p.symbol())) return "미반영: BTCUSDT 자료가 아님";
        if (!known(p.receivedAt(), at)) return "미반영: 수신 시각 누락 또는 평가 시각보다 미래";
        if (p.receivedAt().plus(Duration.ofMinutes(3)).isBefore(at)) return "미반영: 마지막 수신 후 3분 초과";
        if (p.metrics() == null) return "미반영: 계산값 없음";
        var m = p.metrics();
        if (funding) {
            if (!"READY".equals(p.fundingQuality())) return "미반영: Funding 품질 " + p.fundingQuality() + ", 정산 주기·연속 관측 인증 미완료";
            if (!known(m.fundingAt(), p.receivedAt())) return "미반영: Funding 정산 시각 누락 또는 수신보다 미래";
            if (m.fundingIntervalHours() == null || m.fundingIntervalHours().compareTo(BigDecimal.ONE) < 0 || m.fundingIntervalHours().compareTo(BigDecimal.valueOf(24)) > 0) return "미반영: 원천 정산 주기가 없거나 1~24시간 범위 밖";
            if (m.fundingAt().plusSeconds(m.fundingIntervalHours().longValue() * 3600 + 1800).isBefore(at)) return "미반영: 마지막 Funding 정산 이후 원천 주기 + 30분 초과";
            return "미반영: 8시간 환산 Funding 요율 없음";
        }
        if (!"READY".equals(p.priceOiQuality())) return "미반영: 가격·OI 품질 " + p.priceOiQuality();
        if (!known(m.windowStart(), at) || !known(m.windowEnd(), p.receivedAt())) return "미반영: 비교 구간 시각 누락 또는 미래";
        if (!m.windowStart().plus(Duration.ofHours(1)).equals(m.windowEnd())) return "미반영: 가격·OI 비교 구간이 정확히 1시간이 아님";
        if (m.windowEnd().plus(Duration.ofMinutes(15)).isBefore(at)) return "미반영: 가격·OI 비교 구간 종료 후 15분 초과";
        return "미반영: 가격 변화율 또는 OI 변화율 없음";
    }

    private static void metricItems(CompositeRegimeContext r, List<String> ids, List<Item> out, List<Item> risks) {
        var all = r.inputs().environment().domains().stream().flatMap(d -> d.metrics().stream()).toList();
        for (String id : ids) {
            var matches = all.stream().filter(m -> m.id().equals(id)).toList();
            if (matches.size() != 1) { out.add(missing("ENVIRONMENT:" + id, metricLabel(id), matches.size(), "유효 원천의 중복 없는 관측 1개 필요")); continue; }
            var m = matches.getFirst();
            boolean eligible = usableMetric(m, r.asOf());
            boolean crypto = Set.of("BTC_DOMINANCE", "ETH_DOMINANCE", "MARKET_CAP", "VOLUME_24H").contains(id);
            boolean macro = Set.of("VIX", "YIELD_10Y").contains(id);
            out.add(new Item("ENVIRONMENT:" + id, metricLabel(id), eligible ? "ELIGIBLE" : "EXCLUDED", number(m.value()) + " " + m.unit(),
                    "지정 원천·상태 READY·값/기간/수신 시각 유효, 수신 " + (crypto ? "1" : "18") + "시간 이내·관측 종료 " + (macro ? "168" : crypto ? "1" : "72") + "시간 이내",
                    metricIssue(m, r.asOf()) + " · 원천 " + m.provider() + source(m.source()), m.periodEnd(), m.receivedAt()));
            if (eligible && macro) {
                int level = id.equals("VIX") ? m.value().compareTo(BigDecimal.valueOf(30)) >= 0 ? 2 : m.value().compareTo(BigDecimal.valueOf(20)) >= 0 ? 1 : 0
                        : m.value().compareTo(new BigDecimal("4.5")) >= 0 ? 1 : 0;
                risks.add(new Item("MACRO:" + id, metricLabel(id), level == 2 ? "HIGH" : level == 1 ? "CAUTION" : "NO_ELEVATED_FLAG",
                        number(m.value()) + " " + m.unit(), id.equals("VIX") ? "VIX 20 이상 주의 · 30 이상 높음" : "미국 10년물 금리 4.5% 이상 주의",
                        "현재 값 수준에 대한 초기 규칙이에요. 상승·하락 변화율로 만든 경고가 아니며 위험 합계가 아닌 최대 수준에만 반영해요."
                                + " · 원천 " + m.provider() + source(m.source()), m.periodEnd(), m.receivedAt()));
            }
        }
    }

    private static String metricIssue(Metric m, Instant at) {
        if (usableMetric(m, at)) return "반영 가능";
        boolean crypto = Set.of("BTC_DOMINANCE", "ETH_DOMINANCE", "MARKET_CAP", "VOLUME_24H").contains(m.id());
        boolean macro = Set.of("VIX", "YIELD_10Y").contains(m.id());
        boolean provider = switch (m.id()) {
            case "VIX" -> Set.of("CBOE", "FRED_VIX").contains(m.provider());
            case "YIELD_10Y" -> Set.of("US_TREASURY", "FRED_YIELD").contains(m.provider());
            default -> (crypto ? "COINGECKO" : "COINMETRICS").equals(m.provider());
        };
        if (!provider) return "미반영: 허용된 원천 제공자가 아님";
        if (!"READY".equals(m.status())) return "미반영: 원천 상태 " + m.status() + (m.warnings().isEmpty() ? "" : " · " + String.join(" / ", m.warnings()));
        if (m.value() == null) return "미반영: 관측값 없음";
        if (!known(m.receivedAt(), at)) return "미반영: 수신 시각 누락 또는 평가 시각보다 미래";
        if (!known(m.periodStart(), m.periodEnd()) || !known(m.periodEnd(), m.receivedAt())) return "미반영: 관측 기간 누락·역전 또는 관측 종료가 수신보다 미래";
        if (m.receivedAt().plus(Duration.ofHours(crypto ? 1 : 18)).isBefore(at)) return "미반영: 수신 최신성 " + (crypto ? 1 : 18) + "시간 초과";
        return "미반영: 관측 기간 종료 후 " + (macro ? 168 : crypto ? 1 : 72) + "시간 초과";
    }

    private static Item missing(String id, String label, int count, String criterion) {
        return new Item(id, label, "EXCLUDED", count == 0 ? "입력 없음" : "같은 항목 " + count + "개 중복", criterion,
                count == 0 ? "이 Snapshot에는 해당 원천 입력이 없어 확보율에 포함되지 않아요." : "같은 원천/항목이 중복되어 하나를 임의 선택하지 않고 미확보로 처리해요.", null, null);
    }
    // Detail values preserve nonzero low-priced assets and exact threshold-side comparisons.
    static String number(BigDecimal n) { return n == null ? "미확인" : n.stripTrailingZeros().toPlainString(); }
    private static String source(String s) { return s == null || s.isBlank() ? "" : " · 출처 " + s; }
    private static String metricLabel(String id) { return switch (id) {
        case "VIX" -> "VIX · 미국 주식 변동성 지수"; case "YIELD_10Y" -> "미국 10년물 금리";
        case "BTC_DOMINANCE" -> "BTC 도미넌스"; case "ETH_DOMINANCE" -> "ETH 도미넌스";
        case "MARKET_CAP" -> "전체 시가총액"; case "VOLUME_24H" -> "전체 24시간 거래대금";
        case "MVRV" -> "MVRV · 시장가치/실현가치"; case "ACTIVE_ADDRESSES" -> "활성 주소 수"; case "TRANSACTIONS" -> "온체인 거래 수"; default -> id;
    }; }
    private static String riskLabel(String code) { return switch (code) {
        case "DELEVERAGING" -> "가격 변동·포지션 축소 동반"; case "LONG_CROWDING" -> "롱 쏠림 가능성"; case "SHORT_CROWDING" -> "숏 쏠림 가능성";
        case "POSITIVE_FUNDING_EXTREME" -> "양수 Funding 편향"; case "NEGATIVE_FUNDING_EXTREME" -> "음수 Funding 편향"; default -> code;
    }; }
    private static String riskObserved(ProviderContext p, String code) {
        var m = p.metrics();
        String funding = "Funding 8시간 환산 " + number(m.fundingRate8hPercent()) + "%";
        if (code.equals("POSITIVE_FUNDING_EXTREME") || code.equals("NEGATIVE_FUNDING_EXTREME")) return funding;
        String priceOi = "1시간 가격 변화 " + number(m.priceChangePercent()) + "% · OI 변화 " + number(m.openInterestChangePercent()) + "%";
        return code.equals("DELEVERAGING") ? priceOi : priceOi + " · " + funding;
    }
    private static String riskCriterion(String code) { return switch (code) {
        case "DELEVERAGING" -> "1시간 가격 변화 절댓값 ≥ 0.5%이고 OI 변화 ≤ −1% → 위험 높음";
        case "LONG_CROWDING" -> "1시간 가격 변화 ≥ 0.5%, OI 변화 ≥ 1%, Funding 8시간 환산 ≥ 0.03% → 위험 높음";
        case "SHORT_CROWDING" -> "1시간 가격 변화 ≤ −0.5%, OI 변화 ≥ 1%, Funding 8시간 환산 ≤ −0.03% → 위험 높음";
        case "POSITIVE_FUNDING_EXTREME" -> "Funding 8시간 환산 ≥ 0.03% → 위험 주의";
        case "NEGATIVE_FUNDING_EXTREME" -> "Funding 8시간 환산 ≤ −0.03% → 위험 주의"; default -> "미지원 규칙";
    }; }
}
