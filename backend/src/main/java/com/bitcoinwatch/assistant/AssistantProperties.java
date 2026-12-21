package com.bitcoinwatch.assistant;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class AssistantProperties {
    final boolean enabled;
    final String apiKey;
    final String model;
    public AssistantProperties(@Value("${app.assistant.enabled:false}") boolean enabled,
            @Value("${app.assistant.api-key:}") String apiKey, @Value("${app.assistant.model:}") String model) {
        this.enabled = enabled; this.apiKey = apiKey.trim(); this.model = model.trim();
    }
    boolean ready() { return enabled && !apiKey.isBlank() && model.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,99}"); }
    @Override public String toString() { return "AssistantProperties{ready=" + ready() + "}"; }
}
