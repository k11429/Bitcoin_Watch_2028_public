package com.bitcoinwatch.market.derivatives;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DerivativesWindowsController {
    private final DerivativesWindowsService service;
    public DerivativesWindowsController(DerivativesWindowsService service) { this.service = service; }
    @GetMapping("/api/v1/market/derivatives/windows")
    public DerivativesWindowsService.Report get() { return service.report(); }
}
