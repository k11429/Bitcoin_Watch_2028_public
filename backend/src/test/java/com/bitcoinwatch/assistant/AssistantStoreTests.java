package com.bitcoinwatch.assistant;

import static org.assertj.core.api.Assertions.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class AssistantStoreTests {
    private static final Instant NOW = Instant.parse("2026-09-10T05:00:00Z");
    private static ExplanationContext context() {
        return new ExplanationContext("SIGNAL", "Signal 점수 해설", "BINANCE_SPOT:BTCUSDT", "4h", NOW,
                "signal-v1", List.of(new ExplanationContext.Fact("E1", "최종 점수", "55 / 100 · 성공 확률 아님")),
                List.of("서로 다른 점수예요."));
    }
    private static AssistantProperties ready() { return new AssistantProperties(true, "test-secret-not-real", "gpt-5.6-terra"); }

    @Test void freezesContextByOwnerAndDoesNotExposeCredential() {
        var store = new AssistantStore(Clock.fixed(NOW, ZoneOffset.UTC), ready(), (c, h, q) -> "근거에 따른 답변 [E1]");
        String id = store.capture(10, context());
        var view = store.view(10, id);
        assertThat(view.context()).isEqualTo(context());
        assertThat(view.accountId()).isEqualTo(10);
        assertThatThrownBy(() -> store.view(11, id)).isInstanceOfSatisfying(AssistantFailure.class,
                failure -> assertThat(failure.code).isEqualTo("CONTEXT_UNAVAILABLE"));
        assertThat(ready().toString()).doesNotContain("test-secret");
    }

    @Test void sameRequestIdNeverCallsProviderTwice() {
        var calls = new AtomicInteger();
        var store = new AssistantStore(Clock.fixed(NOW, ZoneOffset.UTC), ready(), (c, h, q) -> {
            calls.incrementAndGet(); return "55점은 규칙 점수이지 확률이 아니에요. [E1]";
        });
        String id = store.capture(10, context()), requestId = UUID.randomUUID().toString();
        var first = store.ask(10, id, requestId, "왜 55점이야?", true);
        var duplicate = store.ask(10, id, requestId, "왜 55점이야?", true);
        assertThat(calls).hasValue(1);
        assertThat(first.turns()).hasSize(1).isEqualTo(duplicate.turns());
        assertThat(first.turns().getFirst().evidenceIds()).containsExactly("E1");
        assertThatThrownBy(() -> store.ask(10, id, requestId, "다른 질문", true))
                .isInstanceOfSatisfying(AssistantFailure.class, failure -> assertThat(failure.code).isEqualTo("REQUEST_CONFLICT"));
    }

    @Test void rejectsMissingConsentSecretsAndInventedEvidence() {
        var store = new AssistantStore(Clock.fixed(NOW, ZoneOffset.UTC), ready(), (c, h, q) -> "답변 [E99]");
        String id = store.capture(10, context());
        assertThatThrownBy(() -> store.ask(10, id, UUID.randomUUID().toString(), "설명해줘", false))
                .isInstanceOfSatisfying(AssistantFailure.class, failure -> assertThat(failure.code).isEqualTo("CONSENT_REQUIRED"));
        assertThatThrownBy(() -> store.ask(10, id, UUID.randomUUID().toString(), "OPENAI_API_KEY=secret", true))
                .isInstanceOfSatisfying(AssistantFailure.class, failure -> assertThat(failure.code).isEqualTo("SECRET_IN_QUESTION"));
        var failed = store.ask(10, id, UUID.randomUUID().toString(), "설명해줘", true).turns().getFirst();
        assertThat(failed.status()).isEqualTo("FAILED");
        assertThat(failed.errorCode()).isEqualTo("INVALID_EVIDENCE");
    }

    @Test void buildsStatelessToolFreeRequestAndParsesOnlyAssistantText() {
        var model = new OpenAiExplanationModel(ready(), new ObjectMapper());
        var payload = model.payload(context(), List.of(), "설명해줘");
        assertThat(payload).containsEntry("store", false).containsEntry("stream", false).containsEntry("max_output_tokens", 1600);
        assertThat(payload.get("tools")).isEqualTo(List.of());
        assertThat(payload.toString()).doesNotContain("test-secret-not-real");
        String body = "{\"status\":\"completed\",\"output\":[{\"type\":\"message\",\"role\":\"assistant\",\"content\":[{\"type\":\"output_text\",\"text\":\"설명 [E1]\"}]}]}";
        assertThat(model.parseAnswer(body)).isEqualTo("설명 [E1]");
    }

    private static final class MutableClock extends Clock {
        Instant now = NOW;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test void recordsRequestAndCompletionSeparatelyWithoutChangingThemOnReadOrRetry() {
        var clock = new MutableClock();
        var storeRef = new AtomicReference<AssistantStore>();
        var idRef = new AtomicReference<String>();
        var calls = new AtomicInteger();
        var store = new AssistantStore(clock, ready(), (c,h,q) -> {
            calls.incrementAndGet();
            var pending = storeRef.get().view(10, idRef.get()).turns().getFirst();
            assertThat(pending.status()).isEqualTo("PENDING");
            assertThat(pending.requestedAt()).isEqualTo(NOW);
            assertThat(pending.completedAt()).isNull();
            clock.now = NOW.plusSeconds(13);
            return "근거를 설명해요. [E1]";
        });
        storeRef.set(store); idRef.set(store.capture(10, context()));
        String requestId = UUID.randomUUID().toString();
        var first = store.ask(10, idRef.get(), requestId, "언제 판단한 거야?", true).turns().getFirst();
        assertThat(first.requestedAt()).isEqualTo(NOW);
        assertThat(first.completedAt()).isEqualTo(NOW.plusSeconds(13));
        assertThat(first.createdAt()).isEqualTo(first.completedAt()); // Preserve legacy status-time contract.
        clock.now = NOW.plusSeconds(40);
        assertThat(store.view(10, idRef.get()).turns().getFirst()).isEqualTo(first);
        assertThat(store.ask(10, idRef.get(), requestId, "언제 판단한 거야?", true).turns().getFirst()).isEqualTo(first);
        assertThat(calls).hasValue(1);
        assertThat(store.view(10, idRef.get()).context().asOf()).isEqualTo(NOW);
    }

    @Test void failuresKeepRequestTimeAndRecordWhenFailureWasKnown() {
        for (String scenario : List.of("provider", "runtime", "citation")) {
            var clock = new MutableClock();
            var store = new AssistantStore(clock, ready(), (c,h,q) -> {
                clock.now = NOW.plusSeconds(8);
                if (scenario.equals("provider")) throw new AssistantFailure(502,"PROVIDER_UNAVAILABLE","연결 실패");
                if (scenario.equals("runtime")) throw new IllegalStateException("fixture");
                return "잘못된 근거 [E99]";
            });
            String id = store.capture(10, context());
            var turn = store.ask(10,id,UUID.randomUUID().toString(),"설명해줘",true).turns().getFirst();
            assertThat(turn.status()).isEqualTo("FAILED");
            assertThat(turn.requestedAt()).isEqualTo(NOW);
            assertThat(turn.completedAt()).isEqualTo(NOW.plusSeconds(8));
        }
    }
}
