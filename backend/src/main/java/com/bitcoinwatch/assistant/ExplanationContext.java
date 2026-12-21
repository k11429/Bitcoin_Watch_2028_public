package com.bitcoinwatch.assistant;

import java.time.Instant;
import java.util.List;

/** Public market facts only. No principal, credentials, portfolio or client-supplied scores. */
public record ExplanationContext(String kind, String title, String market, String timeframe, Instant asOf,
        String ruleVersion, List<Fact> facts, List<String> guides) {
    public ExplanationContext { facts = List.copyOf(facts); guides = List.copyOf(guides); }
    public record Fact(String id, String label, String text) { }
}
