package com.bitcoinwatch.market.history;

import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/market/history/collection-quality")
public class CollectionQualityController {
    private final CollectionQualityService service;
    public CollectionQualityController(CollectionQualityService service) { this.service = service; }
    @GetMapping public CollectionQualityService.Report report(@RequestParam MultiValueMap<String, String> parameters) {
        int hours = 24;
        if (!parameters.isEmpty()) {
            var values = parameters.get("hours");
            if (parameters.size() != 1 || values == null || values.size() != 1 || !values.getFirst().matches("24|168"))
                throw new IllegalArgumentException("Only one supported collection quality window is allowed");
            hours = Integer.parseInt(values.getFirst());
        }
        return service.report(hours);
    }
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalid() { return Map.of("code", "INVALID_COLLECTION_QUALITY_QUERY", "message", "집계 기간은 24시간 또는 7일만 선택할 수 있어요."); }
    @ExceptionHandler({DataAccessException.class, org.springframework.transaction.TransactionException.class}) @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Map<String, String> unavailable() { return Map.of("code", "COLLECTION_QUALITY_UNAVAILABLE", "message", "수집 이력을 집계하지 못했어요. 저장소 연결·조회 범위를 확인해야 해요."); }
}
