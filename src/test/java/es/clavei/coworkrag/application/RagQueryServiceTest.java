package es.clavei.coworkrag.application;

import es.clavei.coworkrag.adapters.fake.FakeChatModel;
import es.clavei.coworkrag.adapters.privacy.NoopPrivacyGuard;
import es.clavei.coworkrag.adapters.privacy.RegexPrivacyGuard;
import es.clavei.coworkrag.domain.port.PrivacyGuard;
import es.clavei.coworkrag.domain.error.ConfigurationException;
import es.clavei.coworkrag.domain.error.InvalidLlmOutputException;
import es.clavei.coworkrag.domain.error.ProviderTimeoutException;
import es.clavei.coworkrag.domain.model.Answer;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.ChunkRetriever;
import es.clavei.coworkrag.domain.port.PromptRepository;
import es.clavei.coworkrag.rag.advisor.RagChatClients;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RagQueryServiceTest {

    private static final String TEMPLATE = "C:{{context}}\nQ:{{question}}";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<RetrievedChunk> CHUNKS = List.of(
            retrieved("12.pdf#0", 0.70, 1), retrieved("07.md#3", 0.62, null));

    @Test
    void answerWithValidCitationsReturnsSources() {
        FakeChatModel llm = new FakeChatModel(List.of(Map.of(
                "found", true, "answer", "Cuatro semanas.", "cited_chunk_ids", List.of("12.pdf#0"))));
        Answer answer = service(CHUNKS, llm).ask("¿paternidad?");
        assertThat(answer.requestId()).isEqualTo("req-1");
        assertThat(answer.found()).isTrue();
        assertThat(answer.answer()).isEqualTo("Cuatro semanas.");
        assertThat(answer.redactions()).isEmpty();
        assertThat(answer.sources()).hasSize(1);
        assertThat(answer.sources().getFirst().docId()).isEqualTo("12.pdf");
        assertThat(answer.sources().getFirst().title()).isEqualTo("Doc 12.pdf");
        assertThat(answer.sources().getFirst().section()).isEqualTo("Doc > S");
        assertThat(answer.sources().getFirst().page()).isEqualTo(1);
        assertThat(answer.sources().getFirst().chunkId()).isEqualTo("12.pdf#0");
        assertThat(answer.sources().getFirst().snippet()).isEqualTo("Cuerpo de 12.pdf#0.");
        assertThat(answer.sources().getFirst().status()).isEqualTo(DocumentStatus.CURRENT);
        assertThat(llm.prompts()).containsExactly(buildPromptText(CHUNKS, "¿paternidad?"));
    }

    @Test
    void gateStopsTheQuestionWithoutCallingTheLlm() {
        FakeChatModel llm = new FakeChatModel(List.of());
        Answer answer = service(List.of(retrieved("01.md#0", 0.55, null)), llm).ask("¿paella?");
        assertThat(answer.found()).isFalse();
        assertThat(answer.answer()).isEqualTo(RagQueryService.NOT_FOUND_ANSWER);
        assertThat(answer.sources()).isEmpty();
        assertThat(llm.callCount()).isZero();
        assertThat(llm.prompts()).isEmpty();
    }

    @Test
    void gateWithNoChunksDoesNotCallTheLlm() {
        FakeChatModel llm = new FakeChatModel(List.of());
        assertThat(service(List.of(), llm).ask("¿algo?").found()).isFalse();
        assertThat(llm.callCount()).isZero();
    }

    @Test
    void inventedCitationsAreDiscarded() {
        FakeChatModel llm = new FakeChatModel(List.of(Map.of(
                "found", true, "answer", "x", "cited_chunk_ids", List.of("99.md#0", "07.md#3", "07.md#3"))));
        Answer answer = service(CHUNKS, llm).ask("q");
        assertThat(answer.found()).isTrue();
        assertThat(answer.sources()).extracting(source -> source.chunkId()).containsExactly("07.md#3");
    }

    @Test
    void onlyInventedCitationsMeansNotFound() {
        FakeChatModel llm = new FakeChatModel(List.of(Map.of(
                "found", true, "answer", "Inventado", "cited_chunk_ids", List.of("99.md#0"))));
        Answer answer = service(CHUNKS, llm).ask("q");
        assertThat(answer.found()).isFalse();
        assertThat(answer.answer()).isEqualTo(RagQueryService.NOT_FOUND_ANSWER);
        assertThat(answer.sources()).isEmpty();
    }

    @Test
    void foundWithoutCitationsMeansNotFound() {
        FakeChatModel llm = new FakeChatModel(List.of(Map.of(
                "found", true, "answer", "Sin citas", "cited_chunk_ids", List.of())));
        assertThat(service(CHUNKS, llm).ask("q").found()).isFalse();
    }

    @Test
    void llmNotFoundIgnoresItsCitations() {
        FakeChatModel llm = new FakeChatModel(List.of(Map.of(
                "found", false, "answer", "algo", "cited_chunk_ids", List.of("12.pdf#0"))));
        Answer answer = service(CHUNKS, llm).ask("q");
        assertThat(answer.found()).isFalse();
        assertThat(answer.answer()).isEqualTo(RagQueryService.NOT_FOUND_ANSWER);
        assertThat(answer.sources()).isEmpty();
    }

    @Test
    void llmTimeoutPropagates() {
        FakeChatModel llm = new FakeChatModel(List.of(new ProviderTimeoutException("lento")));
        assertThatThrownBy(() -> service(CHUNKS, llm).ask("q")).isInstanceOf(ProviderTimeoutException.class);
    }

    @Test
    void invalidLlmOutputPropagates() {
        FakeChatModel llm = new FakeChatModel(List.of(new InvalidLlmOutputException("roto")));
        assertThatThrownBy(() -> service(CHUNKS, llm).ask("q")).isInstanceOf(InvalidLlmOutputException.class);
    }

    @Test
    void aMarkdownFenceDoesNotRetryTheModel() {
        FakeChatModel llm = new FakeChatModel(List.of("""
                ```json
                {"found": true, "answer": "Cuatro semanas.", "cited_chunk_ids": ["12.pdf#0"]}
                ```
                """));
        Answer answer = service(CHUNKS, llm).ask("¿paternidad?");
        assertThat(answer.found()).isTrue();
        assertThat(answer.answer()).isEqualTo("Cuatro semanas.");
        assertThat(llm.callCount()).isEqualTo(1);
    }

    @Test
    void retrieverErrorsPropagate() {
        StubRetriever retriever = new StubRetriever(List.of(), new ProviderTimeoutException("embeddings lentos"));
        FakeChatModel llm = new FakeChatModel(List.of());
        assertThatThrownBy(() -> service(List.of(), llm, 0.58, retriever, () -> "req-1").ask("q"))
                .isInstanceOf(ProviderTimeoutException.class);
    }

    @Test
    void missingPromptFailsWhenTheServiceIsBuilt() {
        FakeChatModel llm = new FakeChatModel();
        assertThatThrownBy(() -> new RagQueryService(
                        RagChatClients.create(
                                llm, new NoopPrivacyGuard(), false, new StubRetriever(List.of()), new StubRetriever(List.of()),
                                new DictPrompts(Map.of())),
                        new DictPrompts(Map.of()),
                        new RagRuntimeSettings("v9", "vector", 5, 0.58),
                        1000))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("Prompt not found");
    }

    @Test
    void usesTopKAndANewRequestIdPerQuestion() {
        StubRetriever retriever = new StubRetriever(CHUNKS);
        FakeChatModel llm = new FakeChatModel();
        AtomicInteger n = new AtomicInteger();
        Supplier<String> ids = () -> {
            String suffix = Integer.toHexString(n.incrementAndGet());
            return "a".repeat(32 - suffix.length()) + suffix;
        };
        PromptRepository prompts = new DictPrompts(Map.of("answer_v2", TEMPLATE));
        RagQueryService query = new RagQueryService(
                RagChatClients.create(llm, new NoopPrivacyGuard(), false, retriever, retriever, prompts),
                prompts,
                new RagRuntimeSettings("v2", "vector", 1, 0.58),
                1000,
                ids);
        Answer first = query.ask("a");
        Answer second = query.ask("b");
        assertThat(retriever.calls).containsExactly(new StubRetriever.Call("a", 1), new StubRetriever.Call("b", 1));
        assertThat(first.requestId()).isNotEqualTo(second.requestId());
        assertThat(first.requestId()).hasSize(32);
        assertThat(second.requestId()).hasSize(32);
    }

    @Test
    void logsOneLinePerStep() {
        ListAppender<ILoggingEvent> appender = attachQueryLog();
        FakeChatModel llm = new FakeChatModel(List.of(Map.of(
                "found", true, "answer", "x", "cited_chunk_ids", List.of("12.pdf#0", "99.md#0"))));
        service(CHUNKS, llm).ask("¿paternidad?");
        List<Map<String, Object>> logs = parseLogs(appender);
        assertThat(logs).extracting(log -> log.get("step"))
                .containsExactly("privacy", "retrieve", "gate", "json", "llm", "validate");
        assertThat(logs).allMatch(log -> "req-1".equals(log.get("request_id")));
        assertThat(logs).allMatch(log -> log.get("duration_ms") instanceof Number);
        assertThat(logs.getFirst().get("redactions")).isEqualTo(List.of());
        Map<String, Object> chunk = firstChunk(logs.get(1));
        assertThat(chunk.get("chunk_id")).isEqualTo("12.pdf#0");
        assertThat(chunk.get("doc_id")).isEqualTo("12.pdf");
        assertThat(((Number) chunk.get("vector_score")).doubleValue()).isEqualTo(0.7);
        assertThat(chunk.get("text_rank")).isNull();
        assertThat(((Number) chunk.get("fused_score")).doubleValue()).isEqualTo(0.7);
        assertThat(logs.get(2).get("passed")).isEqualTo(true);
        assertThat(((Number) logs.get(2).get("best_similarity")).doubleValue()).isEqualTo(0.7);
        assertThat(logs.get(3).get("step")).isEqualTo("json");
        assertThat(logs.get(4).get("prompt_version")).isEqualTo("v2");
        assertThat(logs.get(5).get("valid_citations")).isEqualTo(List.of("12.pdf#0"));
        assertThat(logs.get(5).get("discarded_citations")).isEqualTo(List.of("99.md#0"));
        assertThat(logs.get(5).get("found")).isEqualTo(true);
    }

    @Test
    void reusesRequestIdFromMdc() {
        FakeChatModel llm = new FakeChatModel(List.of(Map.of(
                "found", true, "answer", "x", "cited_chunk_ids", List.of("12.pdf#0"))));
        MDC.put("request_id", "b".repeat(32));
        try {
            Answer answer = service(CHUNKS, llm).ask("¿paternidad?");
            assertThat(answer.requestId()).isEqualTo("b".repeat(32));
        }
        finally {
            MDC.remove("request_id");
        }
    }

    @Test
    void gateLogsStopBeforeTheLlm() {
        ListAppender<ILoggingEvent> appender = attachQueryLog();
        service(List.of(retrieved("01.md#0", 0.5, null)), new FakeChatModel(List.of())).ask("q");
        List<Map<String, Object>> logs = parseLogs(appender);
        assertThat(logs).extracting(log -> log.get("step")).containsExactly("privacy", "retrieve", "gate");
        assertThat(logs.get(2).get("passed")).isEqualTo(false);
        assertThat(logs.get(2).get("found")).isEqualTo(false);
    }

    @Test
    void failedStepIsLoggedAsError() {
        ListAppender<ILoggingEvent> appender = attachQueryLog();
        FakeChatModel llm = new FakeChatModel(List.of(new ProviderTimeoutException("lento")));
        assertThatThrownBy(() -> service(CHUNKS, llm).ask("q")).isInstanceOf(ProviderTimeoutException.class);
        ILoggingEvent last = appender.list.getLast();
        assertThat(last.getLevel()).isEqualTo(Level.ERROR);
        Map<String, Object> fields = JSON.readValue(last.getFormattedMessage(), new TypeReference<Map<String, Object>>() {
        });
        assertThat(fields.get("step")).isEqualTo("llm");
        assertThat(fields.get("error")).isEqualTo("ProviderTimeoutException: lento");
    }

    @Test
    void validateCitationsKeepsOrderAndDropsDuplicates() {
        Citations.Result result = Citations.validate(
                List.of("b#0", "x#9", "a#0", "b#0"),
                List.of(retrieved("a#0", 0.9, null), retrieved("b#0", 0.8, null)));
        assertThat(result.valid()).containsExactly("b#0", "a#0");
        assertThat(result.discarded()).containsExactly("x#9");
    }

    @Test
    void personalDataIsMaskedBeforeRetrievalAndLlm() {
        StubRetriever retriever = new StubRetriever(CHUNKS);
        FakeChatModel llm = new FakeChatModel(List.of(Map.of(
                "found", true, "answer", "Los días 15 y último.", "cited_chunk_ids", List.of("07.md#3"))));
        Answer answer = service(CHUNKS, llm, 0.58, retriever, () -> "req-1", new RegexPrivacyGuard(), true)
                .ask("Mi RFC es GODE561231GR8, ¿cuándo me pagan?");
        assertThat(retriever.calls)
                .containsExactly(new StubRetriever.Call("Mi RFC es [RFC], ¿cuándo me pagan?", 5));
        assertThat(llm.prompts().getFirst()).doesNotContain("GODE561231GR8");
        assertThat(llm.prompts().getFirst()).contains("Mi RFC es [RFC], ¿cuándo me pagan?");
        assertThat(answer.redactions()).containsExactly("RFC");
    }

    @Test
    void redactionsAreReportedWhenTheGateStops() {
        Answer answer = service(
                        List.of(retrieved("01.md#0", 0.1, null)),
                        new FakeChatModel(List.of()),
                        0.58,
                        new StubRetriever(List.of(retrieved("01.md#0", 0.1, null))),
                        () -> "req-1",
                        new RegexPrivacyGuard(),
                        true)
                .ask("correo ana@ejemplo.com");
        assertThat(answer.found()).isFalse();
        assertThat(answer.redactions()).containsExactly("EMAIL");
    }

    @Test
    void logsOneLinePerStepWithTheMaskedQuestion() {
        ListAppender<ILoggingEvent> appender = attachQueryLog();
        FakeChatModel llm = new FakeChatModel(List.of(Map.of(
                "found", true, "answer", "x", "cited_chunk_ids", List.of("12.pdf#0", "99.md#0"))));
        service(CHUNKS, llm, 0.58, new StubRetriever(CHUNKS), () -> "req-1", new RegexPrivacyGuard(), true)
                .ask("Mi RFC es GODE561231GR8");
        List<Map<String, Object>> logs = parseLogs(appender);
        assertThat(logs).extracting(log -> log.get("step"))
                .containsExactly("privacy", "retrieve", "gate", "json", "llm", "validate");
        assertThat(logs.getFirst().get("question")).isEqualTo("Mi RFC es [RFC]");
        assertThat(logs.getFirst().get("redactions")).isEqualTo(List.of("RFC"));
        assertThat(((Number) logs.getFirst().get("question_chars")).intValue())
                .isEqualTo("Mi RFC es GODE561231GR8".length());
        String logged = appender.list.stream().map(ILoggingEvent::getFormattedMessage).reduce("", String::concat);
        assertThat(logged).doesNotContain("GODE561231GR8");
    }

    @Test
    void disabledGuardLogsOnlyTheLength() {
        ListAppender<ILoggingEvent> appender = attachQueryLog();
        service(
                        List.of(retrieved("01.md#0", 0.1, null)),
                        new FakeChatModel(List.of()),
                        0.58,
                        new StubRetriever(List.of(retrieved("01.md#0", 0.1, null))),
                        () -> "req-1",
                        new NoopPrivacyGuard(),
                        false)
                .ask("Mi RFC es GODE561231GR8");
        Map<String, Object> privacyLog = parseLogs(appender).getFirst();
        assertThat(privacyLog.get("redactions")).isEqualTo(List.of());
        assertThat(privacyLog).doesNotContainKey("question");
        String logged = appender.list.stream().map(ILoggingEvent::getFormattedMessage).reduce("", String::concat);
        assertThat(logged).doesNotContain("GODE561231GR8");
    }

    @Test
    void snippetDropsContextLinesAndIsCut() {
        String text = "Documento: D · X v1\nSección: D > S\n\n" + "palabra ".repeat(100);
        String snippet = Snippets.make(text, 50);
        assertThat(snippet).doesNotStartWith("Documento");
        assertThat(snippet).hasSize(50).endsWith("…");
        assertThat(Snippets.make("Texto   sin\ncabecera")).isEqualTo("Texto sin cabecera");
    }

    private static RagQueryService service(List<RetrievedChunk> chunks, FakeChatModel llm) {
        return service(chunks, llm, 0.58, new StubRetriever(chunks), () -> "req-1", new NoopPrivacyGuard(), false);
    }

    private static RagQueryService service(
            List<RetrievedChunk> chunks,
            FakeChatModel llm,
            double threshold,
            StubRetriever retriever,
            Supplier<String> requestIds) {
        return service(chunks, llm, threshold, retriever, requestIds, new NoopPrivacyGuard(), false);
    }

    private static RagQueryService service(
            List<RetrievedChunk> chunks,
            FakeChatModel llm,
            double threshold,
            StubRetriever retriever,
            Supplier<String> requestIds,
            PrivacyGuard privacy,
            boolean logQuestion) {
        PromptRepository prompts = new DictPrompts(Map.of("answer_v2", TEMPLATE));
        return new RagQueryService(
                RagChatClients.create(llm, privacy, logQuestion, retriever, retriever, prompts),
                prompts,
                new RagRuntimeSettings("v2", "vector", 5, threshold),
                1000,
                requestIds);
    }

    private static RetrievedChunk retrieved(String chunkId, double score, Integer page) {
        String docId = chunkId.split("#")[0];
        String text = "Documento: Doc " + docId + "\nSección: Doc > S\n\nCuerpo de " + chunkId + ".";
        Chunk chunk = new Chunk(chunkId, docId, 0, "Doc > S", page, text);
        return new RetrievedChunk(chunk, "Doc " + docId, DocumentStatus.CURRENT, score, null, score);
    }

    private static String buildPromptText(List<RetrievedChunk> chunks, String question) {
        return Prompting.buildAnswerPrompt(TEMPLATE, question, chunks);
    }

    private static ListAppender<ILoggingEvent> attachQueryLog() {
        Logger logger = (Logger) LoggerFactory.getLogger("es.clavei.coworkrag.rag.query");
        logger.setLevel(Level.INFO);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private static List<Map<String, Object>> parseLogs(ListAppender<ILoggingEvent> appender) {
        List<Map<String, Object>> logs = new ArrayList<>();
        for (ILoggingEvent event : appender.list) {
            logs.add(JSON.readValue(event.getFormattedMessage(), new TypeReference<Map<String, Object>>() {
            }));
        }
        return logs;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstChunk(Map<String, Object> retrieveLog) {
        List<Map<String, Object>> chunks = (List<Map<String, Object>>) retrieveLog.get("chunks");
        return chunks.getFirst();
    }

    private static final class DictPrompts implements PromptRepository {

        private final Map<String, String> templates;

        private DictPrompts(Map<String, String> templates) {
            this.templates = templates;
        }

        @Override
        public String get(String name, String version) {
            String key = name + "_" + version;
            if (!this.templates.containsKey(key)) {
                throw new ConfigurationException("Prompt not found: " + key);
            }
            return this.templates.get(key);
        }
    }

    private static final class StubRetriever implements ChunkRetriever {

        private final List<RetrievedChunk> chunks;
        private final RuntimeException error;
        private final List<Call> calls = new ArrayList<>();

        private StubRetriever(List<RetrievedChunk> chunks) {
            this(chunks, null);
        }

        private StubRetriever(List<RetrievedChunk> chunks, RuntimeException error) {
            this.chunks = chunks;
            this.error = error;
        }

        @Override
        public List<RetrievedChunk> retrieve(String question, int topK) {
            this.calls.add(new Call(question, topK));
            if (this.error != null) {
                throw this.error;
            }
            return this.chunks.stream().limit(topK).toList();
        }

        private record Call(String question, int topK) {
        }
    }
}
