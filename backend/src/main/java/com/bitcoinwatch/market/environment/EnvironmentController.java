package com.bitcoinwatch.market.environment;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/market/environment")
public class EnvironmentController {
    private final EnvironmentService service;
    public EnvironmentController(EnvironmentService service) { this.service = service; }
    @GetMapping public EnvironmentContext get() { return service.context(); }
    @PostMapping("/refresh-market") public ResponseEntity<Map<String, String>> refreshMarket() {
        return service.refreshMarket() ? ResponseEntity.accepted().body(Map.of("status", "QUEUED"))
                : ResponseEntity.status(429).body(Map.of("status", "COOLDOWN_OR_DISABLED"));
    }
}
