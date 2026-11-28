package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.error.InvalidLlmOutputException;
import es.clavei.coworkrag.domain.error.RagException;
import es.clavei.coworkrag.domain.model.Answer;
import es.clavei.coworkrag.domain.model.LlmAnswer;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.model.Source;
import es.clavei.coworkrag.domain.port.PromptRepository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.MDC;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.model.ChatResponse;

/** Pregunta → cadena de advisors → respuesta citada. */
public final class RagQueryService {

    public static final String NOT_FOUND_ANSWER = "No he encontrado esta información en la documentación interna.";

    private final ChatClient chatClient;
    private final RagRuntimeSettings defaults;
    private final int maxQuestionChars;
    private final Supplier<String> requestIds;

    public RagQueryService(
            ChatClient chatClient,
            PromptRepository prompts,
            RagRuntimeSettings defaults,
            int maxQuestionChars) {
        this(chatClient, prompts, defaults, maxQuestionChars, RagQueryService::newRequestId);
    }

    public RagQueryService(
            ChatClient chatClient,
            PromptRepository prompts,
            RagRuntimeSettings defaults,
            int maxQuestionChars,
            Supplier<String> requestIds) {
        this.chatClient = chatClient;
        this.defaults = defaults;
        this.maxQuestionChars = maxQuestionChars;
        this.requestIds = requestIds;
        prompts.get("answer", defaults.promptVersion());
    }

    public Answer ask(String question) {
        return askTraced(question).answer();
    }

    public QueryTrace askTraced(String question) {
        return askTraced(question, this.defaults);
    }

    public QueryTrace askTraced(String question, RagRuntimeSettings settings) {
        String text = validateQuestion(question);
        String requestId = currentRequestId();
        ChatClientResponse response = invoke(text, settings, false, requestId);
        return toTrace(requestId, response);
    }

    public GenerateReport generate(String question, String promptVersion) {
        String text = validateQuestion(question);
        RagRuntimeSettings settings = promptVersion == null || promptVersion.isBlank()
                ? this.defaults
                : this.defaults.withPromptVersion(promptVersion.strip());
        String requestId = currentRequestId();
        ChatClientResponse response = invoke(text, settings, true, requestId);
        return toGenerateReport(settings, response);
    }

    private ChatClientResponse invoke(String question, RagRuntimeSettings settings, boolean skipGate, String requestId) {
        MDC.put("request_id", requestId);
        try {
            return this.chatClient.prompt()
                    .user(question)
                    .advisors(advisors -> advisors
                            .param(QueryContextKeys.SETTINGS, settings)
                            .param(QueryContextKeys.REQUEST_ID, requestId)
                            .param(QueryContextKeys.SKIP_GATE, skipGate))
                    .call()
                    .chatClientResponse();
        }
        catch (RuntimeException exception) {
            throw unwrap(exception);
        }
        finally {
            MDC.remove("request_id");
        }
    }

    @SuppressWarnings("unchecked")
    private QueryTrace toTrace(String requestId, ChatClientResponse response) {
        Map<String, Object> context = response.context();
        List<RetrievedChunk> chunks = retrieved(context);
        List<String> redactions = redactions(context);
        boolean gatePassed = Boolean.TRUE.equals(context.get(QueryContextKeys.GATE_PASSED));
        if (!gatePassed) {
            return new QueryTrace(notFound(requestId, redactions), chunks, false);
        }
        LlmAnswer llm = parseRequired(response);
        if (!llm.found() || llm.citedChunkIds().isEmpty()) {
            return new QueryTrace(notFound(requestId, redactions), chunks, true);
        }
        Map<String, RetrievedChunk> byId = new LinkedHashMap<>();
        for (RetrievedChunk chunk : chunks) {
            byId.put(chunk.chunk().chunkId(), chunk);
        }
        List<Source> sources = llm.citedChunkIds().stream().map(id -> toSource(byId.get(id))).toList();
        Answer answer = new Answer(requestId, true, llm.answer(), sources, redactions);
        return new QueryTrace(answer, chunks, true);
    }

    @SuppressWarnings("unchecked")
    private GenerateReport toGenerateReport(RagRuntimeSettings settings, ChatClientResponse response) {
        Map<String, Object> context = response.context();
        List<RetrievedChunk> chunks = retrieved(context);
        List<String> redactions = redactions(context);
        LlmAnswer llm = (LlmAnswer) context.get(QueryContextKeys.RAW_LLM_ANSWER);
        if (llm == null) {
            llm = parseRequired(response);
        }
        List<String> discarded = (List<String>) context.get(QueryContextKeys.DISCARDED_CITATIONS);
        if (discarded == null) {
            discarded = Citations.validate(llm.citedChunkIds(), chunks).discarded();
        }
        Double best = Relevance.bestSimilarity(chunks);
        boolean passed = settings.similarityThreshold() != null
                && Relevance.passes(chunks, settings.similarityThreshold());
        return new GenerateReport(chunks, best, settings.similarityThreshold(), passed, redactions, llm, discarded);
    }

    private static LlmAnswer parseRequired(ChatClientResponse response) {
        ChatResponse chatResponse = response.chatResponse();
        if (chatResponse == null || chatResponse.getResult() == null || chatResponse.getResult().getOutput() == null) {
            throw new InvalidLlmOutputException("invalid LLM output");
        }
        String text = chatResponse.getResult().getOutput().getText();
        return LlmAnswers.parse(text);
    }

    private String validateQuestion(String question) {
        String text = question == null ? "" : question.strip();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("question must not be blank");
        }
        if (text.length() > this.maxQuestionChars) {
            throw new IllegalArgumentException("question must be at most " + this.maxQuestionChars + " characters");
        }
        return text;
    }

    private static Answer notFound(String requestId, List<String> redactions) {
        return new Answer(requestId, false, NOT_FOUND_ANSWER, List.of(), redactions);
    }

    private static Source toSource(RetrievedChunk chunk) {
        return new Source(
                chunk.chunk().docId(),
                chunk.docTitle(),
                chunk.chunk().sectionPath(),
                chunk.chunk().page(),
                chunk.chunk().chunkId(),
                Snippets.make(chunk.chunk().text()),
                chunk.docStatus());
    }

    @SuppressWarnings("unchecked")
    private static List<RetrievedChunk> retrieved(Map<String, Object> context) {
        List<RetrievedChunk> chunks = (List<RetrievedChunk>) context.get(QueryContextKeys.RETRIEVED);
        return chunks == null ? List.of() : chunks;
    }

    @SuppressWarnings("unchecked")
    private static List<String> redactions(Map<String, Object> context) {
        List<String> redactions = (List<String>) context.get(QueryContextKeys.REDACTIONS);
        return redactions == null ? List.of() : redactions;
    }

    private String currentRequestId() {
        String fromMdc = MDC.get("request_id");
        if (fromMdc != null && !fromMdc.isBlank()) {
            return fromMdc;
        }
        return this.requestIds.get();
    }

    private static String newRequestId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static RuntimeException unwrap(RuntimeException exception) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof RagException rag) {
                return rag;
            }
            current = current.getCause();
        }
        return exception;
    }
}
