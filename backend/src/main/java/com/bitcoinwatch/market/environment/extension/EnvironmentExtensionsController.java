package com.bitcoinwatch.market.environment.extension;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EnvironmentExtensionsController {
    private final EnvironmentExtensions extensions;
    public EnvironmentExtensionsController(EnvironmentExtensions extensions) { this.extensions = extensions; }
    @GetMapping("/api/v1/market/environment/extensions") public EnvironmentExtensions.Context get() { return extensions.context(); }
}
