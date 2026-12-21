package com.bitcoinwatch.assistant;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** Bounded, process-local explanatory conversations. Not an investment/Signal history store. */
@Service
public class AssistantStore {
    public static final int CONTEXT_LIMIT = 512;
    private final Clock clock;
    private final AssistantProperties settings;
    private final ExplanationModel model;
    private final Map<String, Entry> contexts = new LinkedHashMap<>();
    private final Map<Long, Deque<Instant>> attempts = new HashMap<>();
    private final Set<Long> running = new HashSet<>();
    private final Deque<Instant> globalAttempts = new ArrayDeque<>();
    private static final Pattern CITATION = Pattern.compile("\\[(E[0-9]+)\\]");
    public AssistantStore(Clock marketDataClock, AssistantProperties settings, ExplanationModel model) {
        this.clock = marketDataClock; this.settings = settings; this.model = model;
    }
    public record Turn(String requestId, String question, String answer, List<String> evidenceIds,
            String status, String errorCode, Instant createdAt, Instant requestedAt, Instant completedAt) { }
    public record View(String id, long accountId, ExplanationContext context, Instant expiresAt, boolean configured,
            String provider, String model, int maxQuestions, List<Turn> turns) { }
    private static final class Entry {
        final String id = UUID.randomUUID().toString();
        final long owner;
        final ExplanationContext context;
        Instant expires;
        boolean pinned;
        final List<Turn> turns = new ArrayList<>();
        Entry(long owner, ExplanationContext context, Instant expires) { this.owner = owner; this.context = context; this.expires = expires; }
    }

    public synchronized String capture(long owner, ExplanationContext context) {
        prune();
        if (context == null || context.facts().size() > 80 || context.facts().stream().mapToInt(f -> f.text().length()).sum() > 40_000) return null;
        // Prefer replacing passive dashboard snapshots, never an active explanation conversation.
        while (contexts.values().stream().filter(e -> e.owner == owner).count() >= 128) {
            if (!evict(owner)) return null;
        }
        while (contexts.size() >= CONTEXT_LIMIT) if (!evict(null)) return null;
        var entry = new Entry(owner, context, clock.instant().plusSeconds(900));
        contexts.put(entry.id, entry);
        return entry.id;
    }
    private boolean evict(Long owner) {
        var victim = contexts.values().stream().filter(e -> !e.pinned && (owner == null || e.owner == owner)).findFirst();
        if (victim.isEmpty()) return false;
        contexts.remove(victim.get().id); return true;
    }
    public synchronized View view(long owner, String id) {
        var entry = find(owner, id);
        if (!entry.pinned) {
            if (contexts.values().stream().filter(e -> e.owner == owner && e.pinned).count() >= 8)
                throw new AssistantFailure(429, "CONVERSATION_LIMIT", "열어 둔 해설이 많아요. 기존 해설을 이용하거나 잠시 후 다시 시도해 주세요.");
            entry.pinned = true;
            entry.expires = clock.instant().plusSeconds(1800);
        }
        return describe(entry);
    }
    private View describe(Entry entry) {
        return new View(entry.id, entry.owner, entry.context, entry.expires, settings.ready(), "OpenAI", settings.ready() ? settings.model : "",
                10, List.copyOf(entry.turns));
    }
    private Entry find(long owner, String id) {
        prune();
        var entry = contexts.get(id);
        if (entry == null || entry.owner != owner) throw new AssistantFailure(404, "CONTEXT_UNAVAILABLE", "이 분석의 해설 연결이 만료됐거나 사용할 수 없어요. 화면을 새로 확인한 뒤 다시 열어 주세요.");
        return entry;
    }
    private void prune() {
        Instant at = clock.instant();
        contexts.values().removeIf(e -> !e.expires.isAfter(at) && e.turns.stream().noneMatch(t -> "PENDING".equals(t.status())));
        attempts.values().forEach(q -> { while (!q.isEmpty() && !q.getFirst().plusSeconds(3600).isAfter(at)) q.removeFirst(); });
        attempts.values().removeIf(Deque::isEmpty);
        while (!globalAttempts.isEmpty() && !globalAttempts.getFirst().plusSeconds(86400).isAfter(at)) globalAttempts.removeFirst();
    }

    public View ask(long owner, String id, String requestId, String question, boolean consent) {
        if (!consent) throw new AssistantFailure(400, "CONSENT_REQUIRED", "질문과 분석 근거의 OpenAI 전송에 동의해 주세요.");
        if (question == null || question.isBlank() || question.length() > 1200 || requestId == null || !requestId.matches("[a-f0-9-]{36}"))
            throw new AssistantFailure(400, "INVALID_QUESTION", "질문은 1~1,200자로 입력해 주세요.");
        // Prevent common accidental credential submission. This is not a general personal-data detector.
        if (question.matches("(?s).*(?:sk-[A-Za-z0-9_-]{12,}|OPENAI_API_KEY\\s*=|-----BEGIN .*PRIVATE KEY-----).*"))
            throw new AssistantFailure(400, "SECRET_IN_QUESTION", "API 키나 비밀값을 질문에 넣지 말아 주세요.");
        Entry entry;
        List<Turn> history;
        Instant requestedAt;
        String clean = question.trim();
        synchronized (this) {
            entry = find(owner, id);
            var previous = entry.turns.stream().filter(t -> t.requestId().equals(requestId)).findFirst();
            if (previous.isPresent()) {
                if (!previous.get().question().equals(clean)) throw new AssistantFailure(409, "REQUEST_CONFLICT", "같은 요청 식별자로 다른 질문을 보낼 수 없어요.");
                return describe(entry); // Pending/failed requests also never trigger a duplicate provider call.
            }
            if (!settings.ready()) throw new AssistantFailure(503, "NOT_CONFIGURED", "AI 연결 설정이 아직 없어요. 계산 기준과 근거는 아래에서 확인할 수 있어요.");
            view(owner, id);
            if (entry.turns.size() >= 10) throw new AssistantFailure(429, "QUESTION_LIMIT", "이 분석에서는 최대 10번 질문할 수 있어요. 새 분석으로 해설을 열어 주세요.");
            if (running.contains(owner) || running.size() >= 2) throw new AssistantFailure(429, "BUSY", "이전 AI 답변을 작성 중이에요. 잠시 후 다시 시도해 주세요.");
            var recent = attempts.computeIfAbsent(owner, ignored -> new ArrayDeque<>());
            Instant at = clock.instant();
            if (recent.size() >= 30 || recent.stream().filter(t -> t.plusSeconds(60).isAfter(at)).count() >= 3 || globalAttempts.size() >= 100)
                throw new AssistantFailure(429, "USAGE_LIMIT", "AI 요청 한도에 도달했어요. 자동 재전송하지 않으니 잠시 후 다시 이용해 주세요.");
            recent.addLast(at); globalAttempts.addLast(at); running.add(owner);
            requestedAt = at;
            history = List.copyOf(entry.turns);
            entry.turns.add(new Turn(requestId, clean, "", List.of(), "PENDING", "", at, requestedAt, null));
        }
        Turn completed;
        try {
            String answer = model.answer(entry.context, history, clean);
            var ids = validateCitations(entry.context, answer);
            Instant finishedAt = clock.instant();
            completed = new Turn(requestId, clean, answer, ids, "COMPLETED", "", finishedAt, requestedAt, finishedAt);
        } catch (AssistantFailure failure) {
            Instant finishedAt = clock.instant();
            completed = new Turn(requestId, clean, failure.getMessage(), List.of(), "FAILED", failure.code, finishedAt, requestedAt, finishedAt);
        } catch (RuntimeException failed) {
            Instant finishedAt = clock.instant();
            completed = new Turn(requestId, clean, "답변을 확인하지 못했어요. 자동 재전송하지 않아요.", List.of(), "FAILED", "ANSWER_UNAVAILABLE", finishedAt, requestedAt, finishedAt);
        }
        synchronized (this) {
            running.remove(owner);
            for (int i = 0; i < entry.turns.size(); i++) if (entry.turns.get(i).requestId().equals(requestId)) entry.turns.set(i, completed);
            return describe(entry);
        }
    }
    static List<String> validateCitations(ExplanationContext context, String answer) {
        if (answer == null || answer.isBlank() || answer.length() > 6000) throw new AssistantFailure(502, "INVALID_ANSWER", "답변 형식을 확인하지 못했어요.");
        var known = new HashSet<>(context.facts().stream().map(ExplanationContext.Fact::id).toList());
        var found = new LinkedHashSet<String>();
        var matches = CITATION.matcher(answer);
        while (matches.find()) {
            if (!known.contains(matches.group(1))) throw new AssistantFailure(502, "INVALID_EVIDENCE", "답변의 근거 연결이 올바르지 않아 표시하지 않았어요.");
            found.add(matches.group(1));
        }
        if (found.isEmpty()) throw new AssistantFailure(502, "MISSING_EVIDENCE", "답변에 분석 근거가 연결되지 않아 표시하지 않았어요.");
        return List.copyOf(found);
    }
}
