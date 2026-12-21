package com.bitcoinwatch.market.history;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class IndicatorDynamicsController {
    private final IndicatorDynamicsService service;
    public IndicatorDynamicsController(IndicatorDynamicsService service) { this.service = service; }
    @GetMapping("/api/v1/market/history/dynamics")
    public IndicatorDynamicsService.Report dynamics() { return service.report(); }
}
