package com.bitcoinwatch.market.sentiment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class FearGreedTests {
    static final Instant NOW = Instant.parse("2026-09-21T03:00:00Z");
    static final Instant DAY = Instant.parse("2026-09-21T00:00:00Z");
    static FearGreedSnapshot snapshot(int days) {
        var points = new ArrayList<FearGreedSnapshot.Point>();
        for (int i = 0; i < days; i++) points.add(new FearGreedSnapshot.Point(DAY.minus(Duration.ofDays(i)), 70-i, "Greed"));
        return new FearGreedSnapshot(NOW, points);
    }
    FearGreedEngine.Report report(FearGreedSnapshot snapshot) { return FearGreedEngine.analyze(true, snapshot, NOW, null, null, NOW); }
    @Test void exactDayComparisonsArePointDifferencesAndAveragesIncludeLatest() {
        var r = report(snapshot(31));
        assertThat(r.status()).isEqualTo("READY");
        assertThat(r.changes()).extracting(FearGreedEngine.Change::points).containsExactly(1,7,30);
        assertThat(r.average7d()).isEqualByComparingTo("67");
        assertThat(r.average30d()).isEqualByComparingTo("55.5");
        assertThat(r.includedInRegime()).isFalse(); assertThat(r.historicalReplayEligible()).isFalse();
        assertThat(r.history()).hasSize(31);
    }
    @Test void missingDayIsNotNearestNeighbourOrZeroAndDoesNotBecomeAnAverage() {
        var points = snapshot(31).points().stream().filter(p -> !p.at().equals(DAY.minus(Duration.ofDays(7)))).toList();
        var r = report(new FearGreedSnapshot(NOW, points));
        assertThat(r.changes().get(1).status()).isEqualTo("MISSING_BASELINE");
        assertThat(r.changes().get(1).points()).isNull();
        assertThat(r.average7d()).isNotNull(); assertThat(r.average30d()).isNull();
        assertThat(r.changes().get(2).points()).isEqualTo(30);
    }
    @Test void zeroAndHundredAreValidAndDirectionCanBeNegative() {
        var r = report(new FearGreedSnapshot(NOW,List.of(new FearGreedSnapshot.Point(DAY,0,"Extreme Fear"),
                new FearGreedSnapshot.Point(DAY.minus(Duration.ofDays(1)),100,"Extreme Greed"))));
        assertThat(r.latest().value()).isZero(); assertThat(r.changes().getFirst().points()).isEqualTo(-100);
    }
    @Test void failureAndDisabledNeverPresentPreviousComparisonsAsCurrent() {
        for (var r : List.of(FearGreedEngine.analyze(true,snapshot(31),NOW,null,"failed",NOW),
                FearGreedEngine.analyze(false,snapshot(31),NOW,null,null,NOW))) {
            assertThat(r.latest()).isNotNull(); assertThat(r.average7d()).isNull();
            assertThat(r.changes()).allMatch(c -> c.points() == null);
        }
        assertThat(FearGreedEngine.analyze(true,null,null,null,null,NOW).status()).isEqualTo("WAITING");
    }
    @Test void receiptAndSourceFreshnessAreCheckedIndependentlyIncludingBoundaries() {
        assertThat(FearGreedEngine.analyze(true,snapshot(31),NOW,null,null,NOW.plus(Duration.ofHours(12))).status()).isEqualTo("READY");
        assertThat(FearGreedEngine.analyze(true,snapshot(31),NOW,null,null,NOW.plus(Duration.ofHours(12)).plusSeconds(1)).status()).isEqualTo("STALE");
        assertThat(report(new FearGreedSnapshot(NOW,List.of(new FearGreedSnapshot.Point(NOW.minus(Duration.ofHours(48)),20,"Fear")))).status()).isEqualTo("READY");
        assertThat(report(new FearGreedSnapshot(NOW,List.of(new FearGreedSnapshot.Point(NOW.minus(Duration.ofHours(48)).minusSeconds(1),20,"Fear")))).status()).isEqualTo("STALE");
        assertThat(FearGreedEngine.analyze(true,snapshot(31),NOW,null,null,NOW.minusSeconds(1)).latest()).isNull();
    }
    @Test void rejectsFutureInvalidDuplicateOrUnknownPoints() {
        for (var points : List.of(List.<FearGreedSnapshot.Point>of(), List.of(new FearGreedSnapshot.Point(NOW.plusSeconds(1),20,"Fear")),
                List.of(new FearGreedSnapshot.Point(DAY,101,"Greed")), List.of(new FearGreedSnapshot.Point(DAY,-1,"Fear")),
                List.of(new FearGreedSnapshot.Point(DAY,20,"unknown")),
                List.of(new FearGreedSnapshot.Point(DAY,20,"Fear"),new FearGreedSnapshot.Point(DAY.plusSeconds(1),21,"Fear"))))
            assertThatThrownBy(() -> new FearGreedSnapshot(NOW,points)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void parsesProviderClassificationWithoutInventingThresholdsOrPublicationTimes() {
        var client = new FearGreedClient(mock(HttpClient.class),new ObjectMapper(),Clock.fixed(NOW,ZoneOffset.UTC));
        String body = "{\"data\":[{\"value\":\"47\",\"value_classification\":\"Neutral\",\"timestamp\":\"" + DAY.getEpochSecond() + "\"}],\"metadata\":{\"error\":null}}";
        var s = client.parse(body,NOW);
        assertThat(s.points().getFirst().classification()).isEqualTo("Neutral");
        assertThat(s.points().getFirst().at()).isEqualTo(DAY);
        assertThat(s.receivedAt()).isEqualTo(NOW);
        for (var bad : List.of(body.replace("\"47\"","\"47.5\""),body.replace("\"47\"","\"NaN\""),
                body.replace("\"error\":null","\"error\":\"rate limit\""),"{}","{\"data\":[],\"metadata\":{\"error\":null}}"))
            assertThatThrownBy(() -> client.parse(bad,NOW)).isInstanceOf(RuntimeException.class);
    }
    @Test void rejectsHttpErrorsWithoutInterpretingErrorBody() throws Exception {
        var http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") var response = (java.net.http.HttpResponse<String>)mock(java.net.http.HttpResponse.class);
        when(response.statusCode()).thenReturn(429);
        when(http.send(any(),any(java.net.http.HttpResponse.BodyHandler.class))).thenReturn(response);
        assertThatThrownBy(() -> new FearGreedClient(http,new ObjectMapper(),Clock.fixed(NOW,ZoneOffset.UTC)).fetch())
                .isInstanceOf(java.io.IOException.class).hasMessage("HTTP 429");
    }
}
