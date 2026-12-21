package com.bitcoinwatch.market.sentiment;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FearGreedController {
    private final FearGreedService service;
    public FearGreedController(FearGreedService service) { this.service = service; }
    @GetMapping("/api/v1/market/crypto-sentiment")
    public FearGreedEngine.Report get() { return service.report(); }
}
