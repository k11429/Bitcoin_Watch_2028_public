package com.bitcoinwatch.market.history;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/market/history/recovery")
public class HistoryRecoveryController {
    private final HistoryRecoveryService recovery;
    public HistoryRecoveryController(HistoryRecoveryService recovery) { this.recovery = recovery; }
    @GetMapping public Object status() { return recovery.status(); }
    @ExceptionHandler(org.springframework.dao.DataAccessException.class) @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Object unavailable() { return Map.of("code", "HISTORY_STORAGE_UNAVAILABLE"); }
}
