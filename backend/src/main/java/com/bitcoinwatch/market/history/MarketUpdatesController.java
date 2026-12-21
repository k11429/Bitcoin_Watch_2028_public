package com.bitcoinwatch.market.history;

import com.bitcoinwatch.security.AppUserPrincipal;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/market/updates")
public class MarketUpdatesController {
    public static final String ACCOUNT_HEADER = "X-Market-Updates-Account";
    private final MarketUpdatesService service;
    public MarketUpdatesController(MarketUpdatesService service) { this.service = service; }

    @GetMapping public MarketUpdatesService.Feed feed(@AuthenticationPrincipal AppUserPrincipal principal,
            @RequestHeader(value = ACCOUNT_HEADER, required = false) String expectedAccount,
            @RequestParam Map<String, String> query) {
        long id = verifiedUserId(principal, expectedAccount);
        if (!query.isEmpty()) throw new IllegalArgumentException("This endpoint has no query parameters");
        return service.feed(id);
    }
    @PostMapping("/acknowledgement") public MarketUpdatesService.Ack acknowledge(
            @AuthenticationPrincipal AppUserPrincipal principal, @RequestBody JsonNode request,
            @RequestHeader(value = ACCOUNT_HEADER, required = false) String expectedAccount,
            @RequestParam Map<String, String> query) {
        long id = verifiedUserId(principal, expectedAccount);
        if (!query.isEmpty() || request == null || !request.isObject() || request.size() != 1 || !request.path("publicationId").isTextual())
            throw new IllegalArgumentException("Only publicationId is accepted");
        return service.acknowledge(id, request.path("publicationId").asString());
    }
    private long verifiedUserId(AppUserPrincipal principal, String expectedAccount) {
        if (principal == null || principal.getId() == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if (expectedAccount == null) throw new IllegalArgumentException("Expected account header is required");
        // Assertion about the account already shown by this tab, never authority to select another account.
        if (!principal.getId().toString().equals(expectedAccount)) throw new AccountChanged();
        return principal.getId();
    }
    private static final class AccountChanged extends RuntimeException { }
    @ExceptionHandler(AccountChanged.class) @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, String> accountChanged() {
        return Map.of("code", "MARKET_UPDATES_ACCOUNT_CHANGED", "message", "로그인 계정이 변경되었어요. 화면의 계정을 다시 확인해 주세요.");
    }
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalid() {
        return Map.of("code", "INVALID_MARKET_UPDATES_REQUEST", "message", "확인할 판단 기록 ID를 확인하세요. 계정이나 시장은 지정할 수 없어요.");
    }
    @ExceptionHandler({DataAccessException.class, org.springframework.transaction.TransactionException.class})
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Map<String, String> unavailable() {
        return Map.of("code", "MARKET_UPDATES_STORAGE_UNAVAILABLE", "message", "변화 기록을 안전하게 읽거나 확인 상태를 저장할 수 없어요. 잠시 후 다시 시도해 주세요.");
    }
}
