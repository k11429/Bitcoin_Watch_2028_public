package com.bitcoinwatch.market.derivatives;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Protected by the application's existing authenticated /api policy. */
@RestController
@RequestMapping("/api/v1/market/derivatives")
public class DerivativesController {
    private final DerivativesService service;
    public DerivativesController(DerivativesService service) { this.service = service; }
    @GetMapping public DerivativesContext context() { return service.context(); }
    @GetMapping("/funding-history") public java.util.List<FundingHistoryRecovery.Status> fundingHistory() {
        return service.fundingRecoveryStatus();
    }
}
