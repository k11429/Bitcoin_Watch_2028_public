package com.bitcoinwatch.investment;

import com.bitcoinwatch.security.AppUserPrincipal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/me/investment")
public class InvestmentController {
    public static final String HEADER = "X-Investment-Account";
    private final InvestmentStore store;
    private final InvestmentEvidenceService evidence;
    private final InvestmentDecisionEngine engine;
    public InvestmentController(InvestmentStore store, InvestmentEvidenceService evidence, InvestmentDecisionEngine engine) {
        this.store=store;this.evidence=evidence;this.engine=engine;
    }
    public record Feed(long accountId, String version, InvestmentStore.SavedPlan plan, List<InvestmentStore.Summary> history) { }
    public record DecisionFeed(long accountId, InvestmentStore.Decision decision) { }
    @GetMapping
    public ResponseEntity<Feed> get(@AuthenticationPrincipal AppUserPrincipal user, @RequestHeader(value=HEADER,required=false) String account,
            @RequestParam MultiValueMap<String,String> query) {
        long id=verify(user,account,query);
        return response(new Feed(id,InvestmentDecisionEngine.VERSION,store.plan(id),store.history(id)));
    }
    @PutMapping
    public ResponseEntity<Feed> put(@AuthenticationPrincipal AppUserPrincipal user, @RequestHeader(value=HEADER,required=false) String account,
            @RequestParam MultiValueMap<String,String> query,@RequestBody JsonNode body) {
        long id=verify(user,account,query);
        var plan=store.save(id,InvestmentPlan.revision(body),InvestmentPlan.parse(body));
        return response(new Feed(id,InvestmentDecisionEngine.VERSION,plan,store.history(id)));
    }
    @PostMapping("/evaluate")
    public ResponseEntity<DecisionFeed> evaluate(@AuthenticationPrincipal AppUserPrincipal user,@RequestHeader(value=HEADER,required=false) String account,
            @RequestParam MultiValueMap<String,String> query,@RequestBody JsonNode body) {
        long id=verify(user,account,query);
        long revision=InvestmentPlan.revision(body);
        if (body.size()!=2 || !body.path("requestId").isTextual()) throw new IllegalArgumentException("요청 ID와 저장 버전만 지정해 주세요.");
        String request=uuid(body.path("requestId").asString());
        var old=store.findRequest(id,request);
        if(old!=null) { if(old.planRevision()!=revision)throw InvestmentStore.conflict();return response(new DecisionFeed(id,old)); }
        var saved=store.plan(id);
        if(saved==null)throw new IllegalArgumentException("투자 기준을 먼저 저장해 주세요.");
        if(saved.revision()!=revision)throw InvestmentStore.conflict();
        return response(new DecisionFeed(id,store.record(id,request,saved,engine.evaluate(saved.values(),evidence.capture(saved.values())))));
    }
    @GetMapping("/history/{recordId}")
    public ResponseEntity<DecisionFeed> history(@AuthenticationPrincipal AppUserPrincipal user,@RequestHeader(value=HEADER,required=false) String account,
            @RequestParam MultiValueMap<String,String> query,@PathVariable String recordId) {
        return response(new DecisionFeed(verify(user,account,query),store.decision(user.getId(),uuid(recordId))));
    }
    private long verify(AppUserPrincipal user,String account,MultiValueMap<String,String> query) {
        if(user==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if(!query.isEmpty() || account==null)throw new IllegalArgumentException("계정 확인 헤더가 필요하며 조회 조건은 지원하지 않아요.");
        if(!user.getId().toString().equals(account))throw new ResponseStatusException(HttpStatus.PRECONDITION_FAILED,"로그인 계정이 변경됐어요.");
        return user.getId();
    }
    private String uuid(String value) {
        try { if(!UUID.fromString(value).toString().equals(value))throw new IllegalArgumentException();return value; }
        catch(RuntimeException e){throw new IllegalArgumentException("기록 식별자를 확인해 주세요.");}
    }
    private <T> ResponseEntity<T> response(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
}
