package com.bitcoinwatch.market.history;

import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/market/history/publications")
public class AnalysisPublicationController {
    private final AnalysisPublicationStore store;
    public AnalysisPublicationController(AnalysisPublicationStore store) { this.store = store; }

    @GetMapping public Object list(@RequestParam(defaultValue = "20") int limit, @RequestParam(required = false) String before) {
        return before == null ? store.publications(limit) : store.publications(limit, before);
    }
    @GetMapping("/{id}") public Object detail(@PathVariable String id) {
        return store.publication(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalid() {
        return Map.of("code", "INVALID_PUBLICATION_QUERY", "message", "기록 ID와 조회 한도(1~100)를 확인하세요.");
    }
    @ExceptionHandler(DataAccessException.class) @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Map<String, String> unavailable() {
        return Map.of("code", "PUBLICATION_STORAGE_UNAVAILABLE", "message", "당시 판단 기록 저장소에 연결할 수 없습니다.");
    }
}
