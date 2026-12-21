package com.bitcoinwatch.market.flow;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.sql.Date;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Repository
public class MarketFlowStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    public MarketFlowStore(JdbcTemplate jdbc, ObjectMapper json, Clock marketDataClock) {
        this.jdbc = jdbc; this.json = json; this.clock = marketDataClock;
    }
    public record EtfInput(LocalDate tradeDate, String status, BigDecimal netUsd, boolean completeCoverage,
            Instant publishedAt, String sourceUrl, String note, int expectedRevision) { }
    public record History(String id, Instant assessedAt, String phase, Instant candleThrough, String state,
            String priceStructure, String ruleVersion, String inputHash) { }
    public record Saved(History record, MarketFlowEngine.Assessment assessment, MarketFlowEngine.Inputs inputs) { }
    @Transactional
    public EtfFlows.Entry addEtf(EtfInput input, String actor) {
        Instant now = clock.instant();
        validate(input, now);
        lock();
        var previous = jdbc.query("SELECT * FROM etf_flow_revision WHERE trade_date=? ORDER BY revision DESC LIMIT 1",
                MarketFlowStore::entry, Date.valueOf(input.tradeDate()));
        int oldRevision = previous.isEmpty() ? 0 : previous.getFirst().revision();
        if (input.expectedRevision() != oldRevision) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "ETF 자료가 변경됐어요. 새 목록을 확인한 뒤 다시 저장해 주세요.");
        if (input.status().equals("REVISED") && previous.isEmpty()) throw new IllegalArgumentException("수정할 기존 자료가 없어요.");
        if (!previous.isEmpty() && Set.of("REPORTED","REVISED").contains(previous.getFirst().status())
                && input.status().equals("REPORTED")) throw new IllegalArgumentException("이미 보고된 값의 변경은 수정 보고로 등록해 주세요.");
        if (oldRevision > 0 && input.note().isBlank()) throw new IllegalArgumentException("변경 사유를 입력해 주세요.");
        var e = new EtfFlows.Entry(UUID.randomUUID().toString(), input.tradeDate(), oldRevision + 1, input.status(), input.netUsd(),
                input.completeCoverage(), input.publishedAt(), now, input.sourceUrl(), EtfFlows.COVERAGE, input.note(), hash(json.writeValueAsString(input)));
        jdbc.update("INSERT INTO etf_flow_revision VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)", e.id(), Date.valueOf(e.tradeDate()),
                e.revision(),e.status(),e.netUsd(),e.completeCoverage(),ts(e.publishedAt()),ts(now),e.sourceUrl(),e.coverageId(),e.note(),actor,e.payloadHash());
        return e;
    }
    static void validate(EtfInput i, Instant now) {
        if (i == null || !EtfCalendar.supported(i.tradeDate()) || i.tradeDate().isAfter(now.atZone(EtfCalendar.NEW_YORK).toLocalDate())
                || i.status() == null || !Set.of("PENDING","PARTIAL","REPORTED","REVISED","NON_TRADING_DAY").contains(i.status())
                || i.note() == null || i.note().length() > 500 || i.expectedRevision() < 0)
            throw new IllegalArgumentException("날짜·상태·변경 사유를 확인해 주세요. 달력 지원 범위는 2026~2028년이에요.");
        // Fixed source scope: no network fetch, no arbitrary local URLs, no cross-provider splicing.
        if (!"https://farside.co.uk/btc/".equals(i.sourceUrl())) throw new IllegalArgumentException("첫 버전은 Farside BTC 전체 집계 출처만 지원해요.");
        if (i.publishedAt() != null && (i.publishedAt().isAfter(now)
                || i.publishedAt().isBefore(i.tradeDate().atStartOfDay(EtfCalendar.NEW_YORK).toInstant())))
            throw new IllegalArgumentException("공개 시각은 해당 거래일 이후이면서 현재 시각 이전이어야 해요.");
        if (i.status().equals("NON_TRADING_DAY") != !EtfCalendar.trading(i.tradeDate()))
            throw new IllegalArgumentException("거래일·휴장일 상태가 NYSE 달력과 맞지 않아요.");
        if (Set.of("PENDING","NON_TRADING_DAY").contains(i.status()) && (i.netUsd() != null || i.completeCoverage()))
            throw new IllegalArgumentException("미집계·휴장일에는 금액이나 전체 집계 확인을 넣을 수 없어요. 0이 아닌 빈 값으로 저장해요.");
        if (i.netUsd() != null && (i.netUsd().scale() > 2 || i.netUsd().abs().compareTo(new BigDecimal("1000000000000")) > 0))
            throw new IllegalArgumentException("USD 금액은 소수 둘째 자리까지, 절댓값 1조 이하로 입력해 주세요.");
        if (i.status().equals("PARTIAL") && i.completeCoverage()) throw new IllegalArgumentException("부분 집계는 전체 집계 확인을 선택할 수 없어요.");
        if (Set.of("REPORTED","REVISED").contains(i.status()) && (!i.completeCoverage() || i.netUsd() == null
                || i.publishedAt() == null || i.publishedAt().isBefore(EtfCalendar.close(i.tradeDate()))))
            throw new IllegalArgumentException("보고 완료에는 전체 상품 집계 확인·USD 금액·장 마감 이후 공개 시각이 필요해요.");
    }
    public List<EtfFlows.Entry> etfAt(Instant at) {
        return jdbc.query("SELECT * FROM etf_flow_revision WHERE available_at<=? AND trade_date>=? ORDER BY trade_date DESC, revision DESC",
                MarketFlowStore::entry, ts(at), Date.valueOf(at.atZone(EtfCalendar.NEW_YORK).toLocalDate().minusDays(90)));
    }
    public List<EtfFlows.Entry> etfRevisions(LocalDate date) {
        return jdbc.query("SELECT * FROM etf_flow_revision WHERE trade_date=? ORDER BY revision DESC", MarketFlowStore::entry, Date.valueOf(date));
    }
    @Transactional
    public void save(MarketFlowEngine.Inputs input, MarketFlowEngine.Assessment result, String phase, Instant slot) {
        if (!slot.equals(input.asOf().truncatedTo(java.time.temporal.ChronoUnit.HOURS))
                || !Set.of("HOURLY_PREVIEW","CLOSED_4H").contains(phase)
                || phase.equals("CLOSED_4H") && !MarketFlowService.canRecordClose(slot,result)
                || !new MarketFlowEngine().evaluate(input).equals(result))
            throw new IllegalArgumentException("Invalid assessment recording contract");
        lock();
        if (jdbc.queryForObject("SELECT COUNT(*) FROM market_flow_assessment WHERE slot_at=? AND phase=?",Integer.class,ts(slot),phase) > 0) return;
        String payload = json.writeValueAsString(input);
        String assessmentId=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO market_flow_assessment VALUES (?,?,?,?,?,?,?,?,?,?,?)", assessmentId,ts(slot),phase,
                ts(result.asOf()),ts(result.candleThrough()),result.version(),result.state(),result.priceStructure(),hash(payload),payload,json.writeValueAsString(result));
        if(phase.equals("CLOSED_4H")&&result.version().equals(FlowRules.VERSION)){
            var previous=jdbc.query("SELECT result_json FROM market_flow_assessment WHERE slot_at=? AND phase='CLOSED_4H'",(r,n)->json.readValue(r.getString(1),MarketFlowEngine.Assessment.class),ts(slot.minusSeconds(14400)));
            for(var p:FlowAlerts.evaluate(result,previous.isEmpty()?null:previous.getFirst(),slot,slot.minusSeconds(14400),alerts()))
                jdbc.update("INSERT INTO market_flow_alert VALUES (?,?,?,?,?,?)",UUID.randomUUID().toString(),assessmentId,p.code(),p.severity(),ts(result.asOf()),p.message());
        }
    }
    public List<FlowAlerts.Alert> alerts(){return jdbc.query("SELECT * FROM market_flow_alert ORDER BY created_at DESC LIMIT 100",(r,n)->new FlowAlerts.Alert(r.getString("id"),r.getString("assessment_id"),r.getString("code"),r.getString("severity"),instant(r,"created_at"),r.getString("message")));}
    public boolean recorded(Instant slot, String phase) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM market_flow_assessment WHERE slot_at=? AND phase=?",Integer.class,ts(slot),phase) > 0;
    }
    public List<History> history() {
        return jdbc.query("SELECT * FROM market_flow_assessment ORDER BY assessed_at DESC,phase LIMIT 48",(r,n)->history(r,n));
    }
    public record HistoryPage(int page,boolean hasNext,List<History> rows) { }
    public HistoryPage closedHistory(int page){
        if(page<0||page>1000)throw new IllegalArgumentException("기록 페이지는 0~1000 범위예요.");
        var rows=jdbc.query("SELECT * FROM market_flow_assessment WHERE phase='CLOSED_4H' ORDER BY assessed_at DESC,id DESC LIMIT 25 OFFSET ?",(r,n)->history(r,n),page*24);
        return new HistoryPage(page,rows.size()>24,List.copyOf(rows.subList(0,Math.min(24,rows.size()))));
    }
    public Optional<Saved> find(String id) {
        UUID.fromString(id);
        return jdbc.query("SELECT * FROM market_flow_assessment WHERE id=?", (r,n) -> new Saved(history(r,n),
                json.readValue(r.getString("result_json"),MarketFlowEngine.Assessment.class),
                json.readValue(r.getString("input_json"),MarketFlowEngine.Inputs.class)),id).stream().findFirst();
    }
    private void lock() { jdbc.queryForObject("SELECT id FROM market_flow_lock WHERE id=1 FOR UPDATE",Integer.class); }
    private static History history(ResultSet r, int n) throws SQLException {
        return new History(r.getString("id"),r.getTimestamp("assessed_at").toInstant(),r.getString("phase"),
                instant(r,"candle_through"),r.getString("state"),r.getString("price_structure"),r.getString("rule_version"),r.getString("input_hash"));
    }
    private static EtfFlows.Entry entry(ResultSet r, int n) throws SQLException {
        return new EtfFlows.Entry(r.getString("id"),r.getDate("trade_date").toLocalDate(),r.getInt("revision"),r.getString("status"),
                r.getBigDecimal("net_usd"),r.getBoolean("complete_coverage"),instant(r,"published_at"),instant(r,"available_at"),
                r.getString("source_url"),r.getString("coverage_id"),r.getString("note"),r.getString("payload_hash"));
    }
    private static Instant instant(ResultSet r, String key) throws SQLException { var t=r.getTimestamp(key);return t==null?null:t.toInstant(); }
    private static Timestamp ts(Instant t) { return t==null?null:Timestamp.from(t); }
    public static String hash(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
