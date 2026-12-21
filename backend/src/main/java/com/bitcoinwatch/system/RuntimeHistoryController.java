package com.bitcoinwatch.system;

import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/system/runtime-history")
public class RuntimeHistoryController {
    private final RuntimeHistoryService service;
    public RuntimeHistoryController(RuntimeHistoryService service) { this.service = service; }

    @GetMapping
    public RuntimeHistoryService.Report report(@RequestParam MultiValueMap<String, String> parameters) {
        int hours = 24;
        if (!parameters.isEmpty()) {
            var values = parameters.get("hours");
            if (parameters.size() != 1 || values == null || values.size() != 1 || !values.getFirst().matches("24|168"))
                throw new IllegalArgumentException("Only one supported runtime window is allowed");
            hours = Integer.parseInt(values.getFirst());
        }
        return service.report(hours);
    }

    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalid() { return Map.of("code", "INVALID_RUNTIME_HISTORY_QUERY", "message", "실행 기록 기간은 24시간 또는 7일만 선택할 수 있어요."); }

    @ExceptionHandler({DataAccessException.class, org.springframework.transaction.TransactionException.class})
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Map<String, String> unavailable() { return Map.of("code", "RUNTIME_HISTORY_UNAVAILABLE", "message", "서버 실행 기록을 읽지 못했어요."); }
}
