package com.bitcoinwatch.investment;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import com.fasterxml.jackson.annotation.JsonFormat;

/** Manual position snapshot, never an executed transaction. Amounts stay in the market quote currency. */
public record InvestmentPlan(String provider,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal coreQuantity,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal tradingQuantity,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal averageCost,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal cash,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal otherAssets,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal maxWeightPercent,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal lossBudget,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal feePercent,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal buyBelow,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal takeProfit,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal stopLoss, String thesis, LocalDate reviewDate) {
    static final Set<String> FIELDS = Set.of("revision", "provider", "coreQuantity", "tradingQuantity", "averageCost",
            "cash", "otherAssets", "maxWeightPercent", "lossBudget", "feePercent", "buyBelow", "takeProfit", "stopLoss", "thesis", "reviewDate");
    public String symbol() { return provider.equals("UPBIT") ? "KRW-BTC" : "BTCUSDT"; }
    public String currency() { return provider.equals("UPBIT") ? "KRW" : "USDT"; }
    public String market() { return provider + ":" + symbol(); }
    public BigDecimal quantity() { return coreQuantity.add(tradingQuantity); }
    @com.fasterxml.jackson.annotation.JsonValue
    public java.util.Map<String,Object> jsonValues() {
        var values = new java.util.LinkedHashMap<String,Object>();
        values.put("provider",provider);
        String[] names = {"coreQuantity","tradingQuantity","averageCost","cash","otherAssets","maxWeightPercent","lossBudget","feePercent","buyBelow","takeProfit","stopLoss"};
        BigDecimal[] amounts = {coreQuantity,tradingQuantity,averageCost,cash,otherAssets,maxWeightPercent,lossBudget,feePercent,buyBelow,takeProfit,stopLoss};
        for (int i=0;i<names.length;i++) values.put(names[i],amounts[i]==null?null:amounts[i].toPlainString());
        values.put("thesis",thesis); values.put("reviewDate",reviewDate);
        return values;
    }
    public static long revision(JsonNode body) {
        if (body == null || !body.isObject() || !body.path("revision").isIntegralNumber())
            throw new IllegalArgumentException("저장 버전이 필요해요.");
        long revision = body.path("revision").asLong(-1);
        if (revision < 0 || revision > 1_000_000_000L) throw new IllegalArgumentException("저장 버전이 올바르지 않아요.");
        return revision;
    }
    public static InvestmentPlan parse(JsonNode body) {
        revision(body);
        for (var key : body.propertyNames()) if (!FIELDS.contains(key)) throw new IllegalArgumentException("지원하지 않는 입력 항목이에요.");
        if (!body.path("provider").isTextual() || !Set.of("UPBIT", "BINANCE_SPOT").contains(body.path("provider").asString()))
            throw new IllegalArgumentException("BTC 원화 또는 USDT 시장을 선택해 주세요.");
        String thesis = optionalText(body, "thesis");
        if (thesis.length() > 500 || thesis.chars().anyMatch(c -> c < 32 && c != 10 && c != 13))
            throw new IllegalArgumentException("보유 메모는 500자 이내로 입력해 주세요.");
        LocalDate review = null;
        String date = optionalText(body, "reviewDate");
        if (!date.isEmpty()) {
            try { if (!date.matches("\\d{4}-\\d{2}-\\d{2}")) throw new IllegalArgumentException(); review = LocalDate.parse(date); }
            catch (RuntimeException e) { throw new IllegalArgumentException("재검토 날짜를 확인해 주세요."); }
        }
        var plan = new InvestmentPlan(body.path("provider").asString(), number(body, "coreQuantity", true, false, 8, "21000000"),
                number(body, "tradingQuantity", true, false, 8, "21000000"), number(body, "averageCost", false, true, 8, "1000000000000000"),
                number(body, "cash", false, false, 8, "1000000000000000"), number(body, "otherAssets", false, false, 8, "1000000000000000"),
                number(body, "maxWeightPercent", false, false, 4, "100"), number(body, "lossBudget", false, false, 8, "1000000000000000"),
                number(body, "feePercent", false, false, 4, "5"), number(body, "buyBelow", false, true, 8, "1000000000000000"),
                number(body, "takeProfit", false, true, 8, "1000000000000000"), number(body, "stopLoss", false, true, 8, "1000000000000000"), thesis, review);
        if (plan.quantity().compareTo(new BigDecimal("21000000")) > 0) throw new IllegalArgumentException("BTC 총수량을 확인해 주세요.");
        if (plan.stopLoss != null && (plan.takeProfit != null && plan.stopLoss.compareTo(plan.takeProfit) >= 0
                || plan.buyBelow != null && plan.stopLoss.compareTo(plan.buyBelow) >= 0))
            throw new IllegalArgumentException("손실 제한 가격은 익절 가격·추매 상한 가격보다 낮아야 해요.");
        return plan;
    }
    private static String optionalText(JsonNode body, String key) {
        var value = body.path(key);
        if (value.isMissingNode() || value.isNull()) return "";
        if (!value.isTextual()) throw new IllegalArgumentException(key + " 입력 형식을 확인해 주세요.");
        return value.asString().trim();
    }
    private static BigDecimal number(JsonNode body, String key, boolean required, boolean positive, int scale, String maximum) {
        var value = body.path(key);
        if (value.isMissingNode() || value.isNull()) {
            if (required) throw new IllegalArgumentException("장기·매매 수량을 각각 입력해 주세요. 미보유는 0이에요.");
            return null;
        }
        if (!value.isTextual() || value.asString().length() > 25 || !value.asString().matches("(0|[1-9][0-9]*)(\\.[0-9]{1," + scale + "})?"))
            throw new IllegalArgumentException(key + ": 쉼표 없이 0 이상의 숫자를 입력해 주세요.");
        var result = new BigDecimal(value.asString());
        if (positive && result.signum() == 0 || result.compareTo(new BigDecimal(maximum)) > 0)
            throw new IllegalArgumentException(key + ": 입력 범위를 확인해 주세요.");
        return result;
    }
}
