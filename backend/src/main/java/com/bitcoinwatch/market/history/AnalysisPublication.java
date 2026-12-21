package com.bitcoinwatch.market.history;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext;
import com.bitcoinwatch.analysis.structure.SupportResistanceEvent;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Immutable, scheduled evidence bundle. Reading a publication never runs an analysis engine. */
public record AnalysisPublication(
        String id, String schemaVersion, String kind, Instant evaluatedAt, Instant publishedAt,
        String market, String snapshotId, String configurationVersion, Map<String, String> ruleVersions,
        CompositeRegimeContext regime, IndicatorDynamicsService.Report dynamics, Inputs inputs,
        Map<String, String> settings, List<String> notes) {
    public static final String SCHEMA_VERSION = "analysis-publication-v1";
    public static final String KIND = "SCHEDULED_CAPTURE";

    public record Draft(CompositeRegimeContext regime, IndicatorDynamicsService.Report dynamics,
            List<CandleVersion> candles, List<ZoneLedger> zoneEvents, List<String> evidenceObservationIds,
            Map<String, String> settings, List<String> notes, Map<String, DerivativesSnapshot> derivativesSnapshots) {
        public Draft {
            candles = List.copyOf(candles);
            zoneEvents = List.copyOf(zoneEvents);
            evidenceObservationIds = List.copyOf(evidenceObservationIds);
            settings = java.util.Collections.unmodifiableMap(new java.util.TreeMap<>(settings));
            notes = List.copyOf(notes);
            derivativesSnapshots = java.util.Collections.unmodifiableMap(new java.util.TreeMap<>(derivativesSnapshots));
        }
        public Draft(CompositeRegimeContext regime, IndicatorDynamicsService.Report dynamics,
                List<CandleVersion> candles, List<ZoneLedger> zoneEvents, List<String> evidenceObservationIds,
                Map<String, String> settings, List<String> notes) {
            this(regime, dynamics, candles, zoneEvents, evidenceObservationIds, settings, notes, Map.of());
        }
    }

    public record CandleVersion(String versionId, String timeframe, Long candleId, PriceBar bar,
            Instant closeTime, boolean closed, Instant receivedAt) { }
    public record ZoneLedger(String scope, String status, Instant ledgerEvaluatedAt,
            List<SupportResistanceEvent> events, String note) {
        public ZoneLedger { events = List.copyOf(events); }
    }
    public record Inputs(List<CandleVersion> candles, List<ZoneLedger> zoneEvents,
            List<String> collectionRunIds, List<String> observationVersionIds,
            List<MarketHistoryStore.ObservationVersion> observationVersions,
            Map<String, DerivativesSnapshot> derivativesSnapshots) { }
    public record Summary(String id, Instant evaluatedAt, Instant publishedAt, String summary,
            String quality, String ruleVersion, String market, String schemaVersion,
            int payloadBytes, String payloadSha256) { }
}
