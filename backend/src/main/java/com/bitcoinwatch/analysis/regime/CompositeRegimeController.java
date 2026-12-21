package com.bitcoinwatch.analysis.regime;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CompositeRegimeController {
    private final CompositeRegimeService service;
    public CompositeRegimeController(CompositeRegimeService service) { this.service = service; }
    @GetMapping("/api/v1/market/regime") public CompositeRegimeContext get() { return service.context(); }
}
