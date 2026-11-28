package es.clavei.coworkrag.evaluation;

import es.clavei.coworkrag.application.JsonTexts;
import es.clavei.coworkrag.application.Prompting;
import es.clavei.coworkrag.domain.error.InvalidLlmOutputException;
import es.clavei.coworkrag.domain.error.RagException;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.ClaimCheck;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.FaithfulnessVerdict;
import es.clavei.coworkrag.domain.model.JudgeOutput;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.PromptRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.document.Document;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.EvaluationResponse;
import org.springframework.ai.evaluation.Evaluator;

/**
 * Juez de fidelidad. El modelo lista afirmaciones; la puntuación la calcula el código.
 * Solo lo usa la evaluación.
 */
public final class FaithfulnessJudge implements Evaluator {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ChatClient chatClient;
    private final String template;
    private final String judgeModel;

    public FaithfulnessJudge(
            ChatModel chatModel, PromptRepository prompts, String promptVersion, String judgeModel) {
        this.chatClient = ChatClient.builder(chatModel).build();
        this.template = prompts.get("judge", promptVersion);
        String model = judgeModel == null ? null : judgeModel.strip();
        this.judgeModel = model == null || model.isEmpty() ? null : model;
    }

    /** Verdadero cuando no hay modelo propio y el juez usa el de chat. */
    public boolean selfEvaluation() {
        return this.judgeModel == null;
    }

    public FaithfulnessVerdict judge(String answer, List<RetrievedChunk> sources) {
        String prompt = Prompting.buildJudgePrompt(this.template, answer, sources);
        return score(parse(complete(prompt)));
    }

    @Override
    public EvaluationResponse evaluate(EvaluationRequest evaluationRequest) {
        List<RetrievedChunk> sources = evaluationRequest.getDataList().stream()
                .map(FaithfulnessJudge::toChunk)
                .toList();
        FaithfulnessVerdict verdict = judge(evaluationRequest.getResponseContent(), sources);
        float reported = verdict.score() == null ? 0f : verdict.score().floatValue();
        boolean pass = verdict.score() != null && Double.compare(verdict.score(), 1.0d) == 0;
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("score", verdict.score());
        metadata.put("claims_total", verdict.claimsTotal());
        metadata.put("unsupported_claims", verdict.unsupportedClaims());
        return new EvaluationResponse(pass, reported, "", metadata);
    }

    private String complete(String prompt) {
        try {
            ChatClient.ChatClientRequestSpec spec = this.chatClient.prompt().user(prompt);
            if (this.judgeModel != null) {
                // Spring AI 2.0.2 pide el builder, no el ChatOptions ya construido.
                spec = spec.options(ChatOptions.builder().model(this.judgeModel));
            }
            String text = spec.call().content();
            if (text == null || text.isBlank()) {
                throw new InvalidLlmOutputException("invalid LLM output");
            }
            return text;
        }
        catch (InvalidLlmOutputException exception) {
            throw exception;
        }
        catch (RuntimeException exception) {
            throw unwrap(exception);
        }
    }

    private static FaithfulnessVerdict score(JudgeOutput output) {
        int total = output.claims().size();
        List<String> unsupported = output.claims().stream()
                .filter(claim -> !claim.supported())
                .map(ClaimCheck::claim)
                .toList();
        Double value = total == 0
                ? null
                : EvalRunner.round((total - unsupported.size()) / (double) total, 3);
        return new FaithfulnessVerdict(value, total, unsupported);
    }

    private static JudgeOutput parse(String text) {
        try {
            JsonNode node = JSON.readTree(JsonTexts.unwrap(text));
            if (node == null || !node.isObject()) {
                throw new InvalidLlmOutputException("invalid LLM output");
            }
            if (!node.has("claims")) {
                return new JudgeOutput(List.of());
            }
            JsonNode claims = node.get("claims");
            if (claims == null || !claims.isArray()) {
                throw new InvalidLlmOutputException("invalid LLM output");
            }
            List<ClaimCheck> checks = new ArrayList<>();
            for (JsonNode item : claims) {
                if (item == null || !item.isObject()
                        || !item.has("claim") || !item.get("claim").isString()
                        || !item.has("supported") || !item.get("supported").isBoolean()) {
                    throw new InvalidLlmOutputException("invalid LLM output");
                }
                checks.add(new ClaimCheck(item.get("claim").asString(), item.get("supported").asBoolean()));
            }
            return new JudgeOutput(checks);
        }
        catch (InvalidLlmOutputException exception) {
            throw exception;
        }
        catch (RuntimeException exception) {
            throw new InvalidLlmOutputException("invalid LLM output", exception);
        }
    }

    private static RetrievedChunk toChunk(Document document) {
        String text = document.getText() == null ? "" : document.getText();
        Chunk chunk = new Chunk(document.getId(), document.getId(), 0, "", null, text);
        return new RetrievedChunk(chunk, "", DocumentStatus.CURRENT, null, null, 0.0);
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
