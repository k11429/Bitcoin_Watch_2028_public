package com.bitcoinwatch.investment;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class InvestmentDecisionEngine {
    public static final String VERSION = "investment-decision-v1";
    private static final BigDecimal ZERO = BigDecimal.ZERO, HUNDRED = new BigDecimal("100");
    private static final MathContext MC = MathContext.DECIMAL128;
    public record Horizon(String timeframe, String quality, String state, Integer score, Instant candleThrough) { }
    /** Extracted from validated, closed bars and a single captured Regime. Retained with each decision. */
    public record Evidence(Instant asOf, String market, boolean priceReady, BigDecimal price, BigDecimal previousClose,
            Instant candleThrough, Horizon daily, Horizon weekly, String regimeQuality, String regimeRisk,
            String regimeSnapshotId, String priceInputHash, String trendVersion, String regimeVersion,
            BigDecimal support, BigDecimal resistance, List<String> limitations) { }
    public record Card(String state, String title, List<String> reasons, String nextCheck) { }
    public record Capacity(String status, BigDecimal portfolioValue, BigDecimal btcValue, BigDecimal btcWeightPercent,
            BigDecimal unrealizedPnl, BigDecimal existingTradingRisk, BigDecimal remainingRisk,
            BigDecimal maximumAdditionalQuantity, BigDecimal maximumAdditionalCash, List<String> reasons) { }
    public record Result(String ruleVersion, String market, String currency, Instant evaluatedAt, Instant candleThrough,
            BigDecimal referencePrice, BigDecimal coreQuantity, BigDecimal tradingQuantity, Card core, Card buy,
            Card sell, Card allocation, Capacity capacity, Evidence evidence, List<String> notes) { }

    public Result evaluate(InvestmentPlan plan, Evidence input) {
        if (!plan.market().equals(input.market())) throw new IllegalArgumentException("계획과 평가 시장이 다릅니다.");
        boolean priceReady = input.priceReady() && input.price() != null && input.price().signum() > 0
                && input.candleThrough() != null && !input.candleThrough().isAfter(input.asOf())
                && !input.candleThrough().isBefore(input.asOf().minusSeconds(4 * 3600 + 180));
        var capacity = capacity(plan, priceReady ? input.price() : null);
        boolean longReady = horizonReady(input.daily(), input.asOf()) && horizonReady(input.weekly(), input.asOf());
        boolean down = longReady && (down(input.daily()) || down(input.weekly()));
        boolean up = longReady && input.daily().score() >= 60 && input.weekly().score() >= 60;
        boolean reviewDue = plan.reviewDate() != null && !plan.reviewDate().isAfter(input.asOf().atZone(ZoneId.of("Asia/Seoul")).toLocalDate());
        var coreReasons = new ArrayList<String>();
        coreReasons.add("선택 시장 BTC 일봉·주봉의 가격 조건만 확인하며 장기 투자 논리 전체를 검증하지 않아요.");
        if (plan.coreQuantity().signum() == 0) coreReasons.add("등록한 장기 보유 물량은 0 BTC예요.");
        if (reviewDue) coreReasons.add("직접 정한 장기 보유 재검토 날짜에 도달했어요.");
        String coreState = !longReady ? "HELD" : reviewDue || down ? "REVIEW" : up ? "MAINTAIN" : "MIXED";
        coreReasons.add(!longReady ? "일봉 또는 주봉의 충분하고 유효한 근거를 확보하지 못했어요."
                : "일봉 " + input.daily().score() + "점 · 주봉 " + input.weekly().score() + "점. 방향 규칙 점수이며 성공 확률이 아니에요.");
        var core = card(coreState, !longReady ? "장기 판단 보류" : reviewDue || down ? "장기 가격 조건 재검토" : up ? "장기 가격 조건 유지" : "장기 조건 혼재",
                coreReasons, "다음 일봉·주봉 마감과 보유 메모를 함께 확인해 주세요. 장기 물량의 자동 매도는 없어요.");
        var buyReasons = new ArrayList<String>();
        if (!priceReady) buyReasons.add("유효한 최신 4시간 마감 가격이 필요해요.");
        if (plan.buyBelow() == null) buyReasons.add("추매를 검토할 상한 가격을 설정해 주세요.");
        if (!longReady) buyReasons.add("일봉·주봉 자료가 부족해요.");
        else if (down) buyReasons.add("일봉 또는 주봉의 하락 조건이 있어 추매를 대기해요.");
        if (!"READY".equals(input.regimeQuality()) || !"NO_ELEVATED_FLAG".equals(input.regimeRisk()))
            buyReasons.add("BTC 공통 환경의 위험·자료 조건이 충족되지 않았어요. 기존 경고를 무시하지 않아요.");
        if (!"READY".equals(capacity.status())) buyReasons.add("추가 투입 한도: " + String.join(" ", capacity.reasons()));
        else if (capacity.maximumAdditionalQuantity().signum() == 0) buyReasons.add("현금·비중·매매 손실 한도에서 추가 가능한 수량이 없어요.");
        if (priceReady && plan.buyBelow() != null && input.price().compareTo(plan.buyBelow()) > 0) buyReasons.add("마감 가격이 지정한 추매 상한보다 높아요.");
        if (priceReady && (input.previousClose() == null || input.price().compareTo(input.previousClose()) <= 0)) buyReasons.add("직전 4시간 종가보다 높은 회복 마감을 기다려요.");
        String buyState = buyReasons.isEmpty() ? "CONDITIONS_MET" : !priceReady ? "HELD" : "WAIT";
        var buy = card(buyState, buyReasons.isEmpty() ? "추매 계획 조건 충족" : !priceReady ? "추매 판단 보류" : "추가 매수 대기",
                buyReasons.isEmpty() ? List.of("계획 가격·4시간 회복·장기 방향·공통 위험·계산 한도 조건을 충족했어요. 검증 전 참고 조건이에요.") : buyReasons,
                plan.buyBelow() == null ? "추매 상한 가격을 먼저 정해 주세요." : "4시간 마감 종가가 " + plain(plan.buyBelow()) + " " + plan.currency() + " 이하이면서 직전 종가보다 회복하는지 확인해 주세요.");
        var sellReasons = new ArrayList<String>();
        String sellState, sellTitle;
        if (plan.tradingQuantity().signum() == 0) { sellState = "NO_POSITION"; sellTitle = "매매용 보유 물량 없음"; sellReasons.add("장기 물량을 매매용 물량으로 간주하지 않아요."); }
        else if (!priceReady) { sellState = "HELD"; sellTitle = "매도 조건 판단 보류"; sellReasons.add("4시간 마감 가격 자료를 확인해야 해요."); }
        else if (plan.stopLoss() != null && input.price().compareTo(plan.stopLoss()) <= 0) {
            sellState = "STOP_REVIEW"; sellTitle = "손실 제한 조건 충족"; sellReasons.add("4시간 마감 종가가 직접 정한 매매 물량 손실 제한 가격 이하예요.");
        } else if (plan.takeProfit() != null && input.price().compareTo(plan.takeProfit()) >= 0) {
            sellState = "PROFIT_REVIEW"; sellTitle = "일부 익절 검토"; sellReasons.add("4시간 마감 종가가 직접 정한 매매 물량 익절 가격 이상이에요.");
        } else { sellState = plan.stopLoss() == null && plan.takeProfit() == null ? "NOT_CONFIGURED" : "WAIT"; sellTitle = sellState.equals("WAIT") ? "매도 가격 조건 미충족" : "매도 가격 기준 미설정"; sellReasons.add("낮은 Signal 점수를 매도 명령으로 바꾸지 않아요."); }
        if (plan.stopLoss() == null) sellReasons.add("매매 물량의 손실 제한 가격이 미설정이에요.");
        if (plan.takeProfit() == null) sellReasons.add("매매 물량의 익절 가격이 미설정이에요.");
        var sell = card(sellState, sellTitle, sellReasons, "손실 제한 " + plain(plan.stopLoss()) + " / 익절 " + plain(plan.takeProfit()) + " " + plan.currency() + ". 봉 내부 통과·체결 여부는 판정하지 않아요.");
        boolean overweight = capacity.btcWeightPercent() != null && plan.maxWeightPercent() != null && capacity.btcWeightPercent().compareTo(plan.maxWeightPercent()) > 0;
        var allocation = card(overweight ? "OVER_LIMIT" : capacity.btcWeightPercent() == null || plan.maxWeightPercent() == null ? "HELD" : "WITHIN_LIMIT",
                overweight ? "BTC 비중 한도 초과" : capacity.btcWeightPercent() == null || plan.maxWeightPercent() == null ? "비중 판단 보류" : "입력한 비중 한도 이내",
                List.of("등록한 BTC·현금·다른 자산만을 기준으로 계산해요. 계좌 전체와 자동 대조한 결과가 아니에요."),
                "다른 자산 평가액에는 이 BTC와 현금을 중복해서 넣지 마세요.");
        return new Result(VERSION, plan.market(), plan.currency(), input.asOf(), priceReady ? input.candleThrough() : null,
                priceReady ? input.price() : null, plan.coreQuantity(), plan.tradingQuantity(), core, buy, sell, allocation, capacity, input,
                List.of("사용자가 정한 계획 조건의 연구용 평가이며 수익성 검증·매매 실행이 아니에요.",
                        "가격과 한도는 4시간 마감 종가 기준이에요. 실시간 주문 견적·손절 감시가 아니에요.",
                        "매매 손실 한도는 장기 물량을 제외해요. 갭·슬리피지로 실제 손실은 계산을 넘을 수 있어요.",
                        "저장한 보유량·현금은 실제 거래 후 직접 수정해야 해요. 계획 저장은 거래가 아니에요."));
    }
    private boolean horizonReady(Horizon h, Instant at) {
        if (h == null || !List.of("1d","1w").contains(h.timeframe()) || !"READY".equals(h.quality()) || h.score() == null || h.score() < 0 || h.score() > 100 || h.candleThrough() == null) return false;
        long seconds = h.timeframe().equals("1d") ? 86400 : 604800;
        return !h.candleThrough().isAfter(at) && !h.candleThrough().plusSeconds(seconds + 1800).isBefore(at);
    }
    private boolean down(Horizon h) { return h.score() < 40; }
    private Card card(String state, String title, List<String> reasons, String next) { return new Card(state, title, List.copyOf(reasons), next); }
    static String plain(BigDecimal n) { return n == null ? "미설정" : n.stripTrailingZeros().toPlainString(); }
    public Capacity capacity(InvestmentPlan p, BigDecimal price) {
        var reasons = new ArrayList<String>();
        if (price == null) return new Capacity("HELD", null, null, null, null, null, null, null, null, List.of("유효한 기준가격이 필요해요."));
        BigDecimal btcValue = p.quantity().multiply(price, MC);
        BigDecimal total = p.cash() == null || p.otherAssets() == null ? null : btcValue.add(p.cash()).add(p.otherAssets());
        BigDecimal weight = total == null || total.signum() == 0 ? null : btcValue.multiply(HUNDRED).divide(total, MC);
        BigDecimal pnl = p.averageCost() == null ? null : price.subtract(p.averageCost()).multiply(p.quantity());
        if (p.cash() == null) reasons.add("사용 가능 현금 미설정.");
        if (p.otherAssets() == null) reasons.add("다른 자산 평가액 미설정. 없으면 0을 입력해 주세요.");
        if (p.maxWeightPercent() == null) reasons.add("BTC 최대 비중 미설정.");
        if (p.lossBudget() == null) reasons.add("매매 물량 손실 한도 미설정.");
        if (p.feePercent() == null) reasons.add("편도 수수료율 미설정.");
        if (p.stopLoss() == null) reasons.add("손실 제한 가격 미설정.");
        else if (p.stopLoss().compareTo(price) >= 0) reasons.add("손실 제한 가격이 기준가격 이상이에요. 추매 한도를 제공하지 않아요.");
        if (total != null && total.signum() == 0) reasons.add("입력 기준 자산이 0이에요.");
        if (!reasons.isEmpty()) return new Capacity("HELD", total, btcValue, weight, pnl, null, null, null, null, List.copyOf(reasons));
        BigDecimal fee = p.feePercent().divide(HUNDRED, MC), stop = p.stopLoss();
        BigDecimal riskPerExisting = price.subtract(stop).add(stop.multiply(fee));
        BigDecimal existing = p.tradingQuantity().multiply(riskPerExisting);
        BigDecimal remaining = p.lossBudget().subtract(existing).max(ZERO);
        BigDecimal costPerNew = price.multiply(BigDecimal.ONE.add(fee));
        BigDecimal riskPerNew = costPerNew.subtract(stop.multiply(BigDecimal.ONE.subtract(fee)));
        BigDecimal targetWeight = p.maxWeightPercent().divide(HUNDRED, MC);
        // Purchase fees reduce portfolio value: (BTC + xP) / (assets - xP*f) <= targetWeight.
        BigDecimal headroom = total.multiply(targetWeight).subtract(btcValue).max(ZERO);
        BigDecimal maxByWeight = headroom.divide(price.multiply(BigDecimal.ONE.add(targetWeight.multiply(fee))), MC);
        BigDecimal maxByCash = p.cash().divide(costPerNew, MC);
        BigDecimal maxByRisk = remaining.divide(riskPerNew, MC);
        BigDecimal quantity = maxByWeight.min(maxByCash).min(maxByRisk).max(ZERO).setScale(8, RoundingMode.DOWN);
        return new Capacity("READY", total, btcValue, weight, pnl, existing, remaining, quantity, quantity.multiply(costPerNew),
                List.of("현금·BTC 비중·장기 물량을 제외한 매매 손실 한도의 최소값이에요.",
                        "수수료는 매수·손실 제한가 매도에 같은 편도율을 적용했어요. 슬리피지·갭은 미포함이에요."));
    }
}
