package com.bitcoinwatch.assistant;

import com.bitcoinwatch.security.AppUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/me/assistant")
public class AssistantController {
    private final AssistantStore store;
    private final ObjectMapper json;
    public AssistantController(AssistantStore store, ObjectMapper json) { this.store = store; this.json = json; }
    @GetMapping("/contexts/{id}")
    public ResponseEntity<AssistantStore.View> get(@AuthenticationPrincipal AppUserPrincipal principal,
            @RequestHeader(value = "X-Assistant-Account", required = false) String expected,
            @RequestParam Map<String, String> query, @PathVariable String id) {
        return ok(store.view(owner(principal, expected, query), id));
    }
    @PostMapping(value = "/contexts/{id}/messages", consumes = "application/json")
    public ResponseEntity<AssistantStore.View> ask(@AuthenticationPrincipal AppUserPrincipal principal,
            @RequestHeader(value = "X-Assistant-Account", required = false) String expected,
            @RequestParam Map<String, String> query, @PathVariable String id, HttpServletRequest request) throws IOException {
        long owner = owner(principal, expected, query);
        byte[] bytes = request.getInputStream().readNBytes(8193);
        if (bytes.length > 8192) throw new AssistantFailure(413, "REQUEST_TOO_LARGE", "질문이 너무 길어요.");
        tools.jackson.databind.JsonNode body;
        try { body = json.readTree(new String(bytes, StandardCharsets.UTF_8)); }
        catch (RuntimeException invalid) { throw new AssistantFailure(400, "INVALID_REQUEST", "질문 형식을 확인해 주세요."); }
        if (body == null || !body.isObject() || body.size() != 3 || !body.path("requestId").isTextual()
                || !body.path("question").isTextual() || !body.path("consent").isBoolean())
            throw new AssistantFailure(400, "INVALID_REQUEST", "requestId·question·consent만 지정해 주세요.");
        return ok(store.ask(owner, id, body.path("requestId").asString(), body.path("question").asString(), body.path("consent").asBoolean()));
    }
    private long owner(AppUserPrincipal principal, String expected, Map<String, String> query) {
        if (principal == null) throw new AssistantFailure(401, "UNAUTHENTICATED", "로그인이 필요해요.");
        if (!query.isEmpty()) throw new AssistantFailure(400, "INVALID_REQUEST", "조회 매개변수는 지원하지 않아요.");
        if (expected == null) throw new AssistantFailure(400, "ACCOUNT_REQUIRED", "계정 확인 정보가 필요해요.");
        if (!principal.getId().toString().equals(expected)) throw new AssistantFailure(412, "ACCOUNT_CHANGED", "로그인 계정이 변경됐어요. 다시 로그인해 주세요.");
        return principal.getId();
    }
    private ResponseEntity<AssistantStore.View> ok(AssistantStore.View view) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view); }
    @ExceptionHandler(AssistantFailure.class)
    ResponseEntity<Map<String, String>> failure(AssistantFailure failure) {
        return ResponseEntity.status(failure.status).cacheControl(CacheControl.noStore()).body(Map.of("code", failure.code, "message", failure.getMessage()));
    }
}
