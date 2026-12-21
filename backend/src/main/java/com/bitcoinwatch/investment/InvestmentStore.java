package com.bitcoinwatch.investment;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
public class InvestmentStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    public InvestmentStore(JdbcTemplate jdbc, ObjectMapper json, Clock marketDataClock) { this.jdbc=jdbc; this.json=json; this.clock=marketDataClock; }
    public record SavedPlan(long revision, Instant updatedAt, InvestmentPlan values) { }
    public record Decision(String id, String requestId, long planRevision, Instant planUpdatedAt, Instant recordedAt,
            InvestmentPlan plan, InvestmentDecisionEngine.Result result, List<String> changes) { }
    public record Summary(String id, long planRevision, Instant evaluatedAt, String market, String currency,
            String core, String buy, String sell, List<String> changes) { }
    @Transactional(readOnly=true)
    public SavedPlan plan(long user) {
        return jdbc.query("SELECT revision,updated_at,payload_json FROM investment_plan WHERE user_id=?",
                (r,n) -> new SavedPlan(r.getLong(1), r.getTimestamp(2).toInstant(), json.readValue(r.getString(3),InvestmentPlan.class)),user)
                .stream().findFirst().orElse(null);
    }
    @Transactional
    public SavedPlan save(long user, long expected, InvestmentPlan plan) {
        lock(user);
        var old = plan(user);
        if ((old == null ? 0 : old.revision()) != expected) throw conflict();
        long revision = expected + 1;
        var at = Timestamp.from(clock.instant());
        String payload = json.writeValueAsString(plan);
        if (old == null) jdbc.update("INSERT INTO investment_plan(user_id,revision,updated_at,payload_json) VALUES (?,?,?,?)",user,revision,at,payload);
        else jdbc.update("UPDATE investment_plan SET revision=?,updated_at=?,payload_json=? WHERE user_id=?",revision,at,payload,user);
        jdbc.update("INSERT INTO investment_plan_version(user_id,revision,saved_at,payload_json) VALUES (?,?,?,?)",user,revision,at,payload);
        return new SavedPlan(revision,at.toInstant(),plan);
    }
    @Transactional(readOnly=true)
    public Decision findRequest(long user, String request) {
        return jdbc.query("SELECT payload_json FROM investment_decision WHERE user_id=? AND request_id=?",
                (r,n) -> json.readValue(r.getString(1),Decision.class),user,request).stream().findFirst().orElse(null);
    }
    @Transactional(readOnly=true)
    public Decision decision(long user, String id) {
        return jdbc.query("SELECT payload_json FROM investment_decision WHERE user_id=? AND id=?",
                (r,n) -> json.readValue(r.getString(1),Decision.class),user,id).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    @Transactional(readOnly=true)
    public List<Summary> history(long user) {
        return recent(user,20).stream().map(d -> new Summary(d.id(),d.planRevision(),d.result().evaluatedAt(),d.result().market(),d.result().currency(),
                d.result().core().title(),d.result().buy().title(),d.result().sell().title(),d.changes())).toList();
    }
    private List<Decision> recent(long user, int limit) {
        return jdbc.query("SELECT payload_json FROM investment_decision WHERE user_id=? ORDER BY recorded_at DESC,id DESC LIMIT ?",
                (r,n) -> json.readValue(r.getString(1),Decision.class),user,limit);
    }
    @Transactional
    public Decision record(long user, String request, SavedPlan saved, InvestmentDecisionEngine.Result result) {
        lock(user);
        var duplicate = findRequest(user,request);
        if (duplicate != null) {
            if (duplicate.planRevision() != saved.revision()) throw conflict();
            return duplicate;
        }
        var current = plan(user);
        if (current == null || current.revision() != saved.revision()) throw conflict();
        if (!saved.values().market().equals(result.market())) throw new IllegalArgumentException("평가 시장 불일치");
        var previous = recent(user,1).stream().findFirst().orElse(null);
        Instant now = clock.instant();
        if (previous != null && previous.planRevision() == saved.revision() && previous.recordedAt().plusSeconds(60).isAfter(now))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "같은 계획의 새 판단은 1분 간격으로 저장할 수 있어요.");
        var changes = new ArrayList<String>();
        if (previous == null) changes.add("첫 판단 기록이에요.");
        else if (previous.planRevision() != saved.revision()) changes.add("투자 기준이 변경됐어요. 이전 기록은 당시 기준으로 유지해요.");
        else {
            changed(changes,"장기 판단",previous.result().core(),result.core());
            changed(changes,"추매 판단",previous.result().buy(),result.buy());
            changed(changes,"매도 판단",previous.result().sell(),result.sell());
            changed(changes,"비중 판단",previous.result().allocation(),result.allocation());
            if (!Objects.equals(previous.result().evidence().regimeRisk(),result.evidence().regimeRisk())) changes.add("BTC 시장 위험 상태가 달라졌어요.");
            if (!Objects.equals(previous.result().candleThrough(),result.candleThrough())) changes.add("판단에 사용한 4시간 마감 봉이 달라졌어요.");
            if (!Objects.equals(previous.result().capacity().status(),result.capacity().status())) changes.add("추가 투입 한도 계산 가능 여부가 달라졌어요.");
            if (changes.isEmpty()) changes.add("직전 기록과 판단 상태는 같아요. 숫자·시각은 이번 근거에서 확인해 주세요.");
        }
        var item = new Decision(UUID.randomUUID().toString(),request,saved.revision(),saved.updatedAt(),now,saved.values(),result,List.copyOf(changes));
        jdbc.update("INSERT INTO investment_decision(id,user_id,request_id,plan_revision,evaluated_at,recorded_at,payload_json) VALUES (?,?,?,?,?,?,?)",
                item.id(),user,request,saved.revision(),Timestamp.from(result.evaluatedAt()),Timestamp.from(now),json.writeValueAsString(item));
        return item;
    }
    private void changed(List<String> changes, String label, InvestmentDecisionEngine.Card old, InvestmentDecisionEngine.Card next) {
        if (!old.state().equals(next.state())) changes.add(label + ": " + old.title() + " → " + next.title());
    }
    private void lock(long user) {
        if (jdbc.queryForList("SELECT id FROM users WHERE id=? FOR UPDATE",Long.class,user).isEmpty()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
    static ResponseStatusException conflict() { return new ResponseStatusException(HttpStatus.CONFLICT,"다른 화면에서 기준이 변경됐어요. 내 기준을 다시 불러와 주세요."); }
}
