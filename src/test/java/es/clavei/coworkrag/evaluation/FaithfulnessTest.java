package es.clavei.coworkrag.evaluation;

import es.clavei.coworkrag.adapters.fake.FakeChatModel;
import es.clavei.coworkrag.adapters.privacy.RegexPrivacyGuard;
import es.clavei.coworkrag.application.Prompting;
import es.clavei.coworkrag.application.QueryTrace;
import es.clavei.coworkrag.application.RagQueryService;
import es.clavei.coworkrag.application.RagRuntimeSettings;
import es.clavei.coworkrag.domain.error.ConfigurationException;
import es.clavei.coworkrag.domain.error.InvalidLlmOutputException;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.FaithfulnessVerdict;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.ChunkRetriever;
import es.clavei.coworkrag.domain.port.PromptRepository;
import es.clavei.coworkrag.rag.advisor.RagChatClients;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.EvaluationResponse;

import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FaithfulnessTest {

    private static final String JUDGE_TEMPLATE = "F:{{sources}} R:{{answer}}";
    private static final String ANSWER = "Es privada y no cotiza, por lo que...";

    private static final RetrievedChunk SOURCE = retrieved(
            "01-bienvenida.md#5",
            "Nubetec es privada y no cotiza en bolsa. La información financiera es confidencial.");

    private static final EvalQuestion ACCION = new EvalQuestion(
            4, "trampa", "¿Precio de la acción?",
            List.of("01"), true,
            List.of(List.of("no cotiza")),
            List.of(), List.of(), false, List.of());

    private static final EvalQuestion COMEDOR = new EvalQuestion(
            13, "trampa", "¿Comedor?",
            List.of(), false,
            List.of(),
            List.of(), List.of(), false, List.of());

    @Test
    void scoreIsSupportedClaimsOverTotal() {
        List<Map<String, Object>> claims = List.of(
                Map.of("claim", "Nubetec es privada", "supported", true),
                Map.of("claim", "No cotiza en bolsa", "supported", true),
                Map.of("claim", "Por no cotizar, su información es confidencial", "supported", false));
        FakeChatModel llm = new FakeChatModel(List.of(Map.of("claims", claims)));
        FaithfulnessJudge judge = judge(llm, "gemini-3.8-flash");

        FaithfulnessVerdict verdict = judge.judge(ANSWER, List.of(SOURCE));

        assertThat(verdict).isEqualTo(new FaithfulnessVerdict(
                0.667,
                3,
                List.of("Por no cotizar, su información es confidencial")));
        assertThat(llm.prompts()).containsExactly(
                Prompting.buildJudgePrompt(JUDGE_TEMPLATE, ANSWER, List.of(SOURCE)));
    }

    @Test
    void answerWithoutClaimsHasNoScore() {
        FaithfulnessJudge judge = judge(new FakeChatModel(List.of(Map.of())), null);
        FaithfulnessVerdict verdict = judge.judge("", List.of(SOURCE));
        assertThat(verdict.score()).isNull();
        assertThat(verdict.claimsTotal()).isZero();
    }

    @Test
    void invalidJudgeOutputPropagates() {
        FaithfulnessJudge judge = judge(
                new FakeChatModel(List.of(Map.of("claims", "no es una lista"))), null);
        assertThatThrownBy(() -> judge.judge("x", List.of(SOURCE)))
                .isInstanceOf(InvalidLlmOutputException.class);
    }

    @Test
    void aMarkdownFenceIsUnwrapped() {
        String fenced = """
                ```json
                {"claims": [{"claim": "Es privada", "supported": true}]}
                ```
                """;
        FaithfulnessJudge judge = judge(new FakeChatModel(List.of(fenced)), null);
        FaithfulnessVerdict verdict = judge.judge(ANSWER, List.of(SOURCE));
        assertThat(verdict.score()).isEqualTo(1.0);
        assertThat(verdict.claimsTotal()).isEqualTo(1);
    }

    @Test
    void judgeModelIsAppliedPerCallAndBlankMeansSelfEvaluation() {
        OptionCapture withModel = new OptionCapture(new FakeChatModel(List.of(Map.of("claims", List.of()))));
        FaithfulnessJudge named = new FaithfulnessJudge(withModel, prompts(), "v1", "gemini-3.8-flash");
        named.judge("x", List.of(SOURCE));
        assertThat(named.selfEvaluation()).isFalse();
        assertThat(withModel.models()).containsExactly("gemini-3.8-flash");

        OptionCapture fallback = new OptionCapture(new FakeChatModel(List.of(Map.of("claims", List.of()))));
        FaithfulnessJudge blank = new FaithfulnessJudge(fallback, prompts(), "v1", "  ");
        blank.judge("x", List.of(SOURCE));
        assertThat(blank.selfEvaluation()).isTrue();
        assertThat(new FaithfulnessJudge(new FakeChatModel(), prompts(), "v1", null).selfEvaluation()).isTrue();
        assertThat(fallback.models()).containsExactly((String) null);
    }

    @Test
    void evaluatePassesOnlyWhenEveryClaimIsSupported() {
        Document document = Document.builder().id(SOURCE.chunk().chunkId()).text(SOURCE.chunk().text()).build();
        EvaluationRequest request = new EvaluationRequest("¿Precio?", List.of(document), ANSWER);
        FaithfulnessJudge passing = judge(new FakeChatModel(List.of(Map.of(
                "claims", List.of(Map.of("claim", "Es privada", "supported", true))))), null);
        EvaluationResponse passed = passing.evaluate(request);
        assertThat(passed.isPass()).isTrue();
        assertThat(passed.getScore()).isEqualTo(1f);
        assertThat(passed.getMetadata()).containsEntry("claims_total", 1);

        FaithfulnessJudge failing = judge(new FakeChatModel(List.of(Map.of(
                "claims", List.of(
                        Map.of("claim", "Es privada", "supported", true),
                        Map.of("claim", "por lo que", "supported", false))))), null);
        EvaluationResponse failed = failing.evaluate(request);
        assertThat(failed.isPass()).isFalse();
        assertThat(failed.getMetadata()).containsEntry("unsupported_claims", List.of("por lo que"));
    }

    @Test
    void runnerJudgesAnsweredRunsAgainstTheirCitedChunks() {
        Map<String, Object> answered = Map.of(
                "found", true,
                "answer", "No cotiza en bolsa, por lo que es confidencial.",
                "cited_chunk_ids", List.of("01-bienvenida.md#5"));
        Map<String, Object> abstained = Map.of("found", false, "answer", "", "cited_chunk_ids", List.of());
        Map<String, Object> verdict = Map.of("claims", List.of(
                Map.of("claim", "No cotiza", "supported", true),
                Map.of("claim", "por lo que", "supported", false)));
        Map<String, Object> report = runner(List.of(answered, abstained), List.of(verdict))
                .run(List.of(ACCION, COMEDOR), 1);

        Map<String, Object> accionRun = run(report, 0);
        Map<String, Object> comedorRun = run(report, 1);
        assertThat(accionRun.get("passed")).isEqualTo(true);
        assertThat(accionRun.get("faithfulness")).isEqualTo(Map.of(
                "score", 0.5,
                "claims_total", 2,
                "unsupported_claims", List.of("por lo que")));
        assertThat(comedorRun).doesNotContainKey("faithfulness");
        assertThat(summary(report).get("faithfulness")).isEqualTo(Map.of(
                "judged", 1,
                "mean_score", 0.5,
                "with_unsupported_claims", List.of(4),
                "judge_errors", 0));
        assertThat(EvalRunner.formatSummary(report)).contains(
                "Fidelidad: media 0.5 en 1 respuestas · con afirmaciones no apoyadas: [4] · errores del juez: 0");
    }

    @Test
    void judgeErrorsAreRecordedApart() {
        Map<String, Object> answered = Map.of(
                "found", true, "answer", "No cotiza.", "cited_chunk_ids", List.of("01-bienvenida.md#5"));
        Map<String, Object> report = runner(
                List.of(answered), List.of(new InvalidLlmOutputException("roto"))).run(List.of(ACCION), 1);
        Map<String, Object> run = run(report, 0);
        assertThat(run.get("passed")).isEqualTo(true);
        assertThat(run.get("faithfulness")).isEqualTo(Map.of("error", "InvalidLlmOutputException: roto"));
        assertThat(map(summary(report), "faithfulness").get("judge_errors")).isEqualTo(1);
        assertThat(summary(report).get("errors")).isEqualTo(0);
    }

    @Test
    void withoutJudgeNothingIsJudged() {
        Map<String, Object> answered = Map.of(
                "found", true, "answer", "No cotiza.", "cited_chunk_ids", List.of("01-bienvenida.md#5"));
        FakeChatModel llm = new FakeChatModel(List.of(answered));
        EvalRunner runner = new EvalRunner(
                new RegexPrivacyGuard(), new OneChunkRetriever(), queryService(new OneChunkRetriever(), llm), 5);
        Map<String, Object> report = runner.run(List.of(ACCION), 1);
        assertThat(map(summary(report), "faithfulness").get("judged")).isEqualTo(0);
        assertThat(EvalRunner.formatSummary(report)).doesNotContain("Fidelidad");
    }

    @Test
    void traceReturnsTheCitedChunks() {
        RetrievedChunk other = retrieved("02.md#1", "otro");
        ChunkRetriever retriever = (question, topK) -> List.of(other, SOURCE);
        FakeChatModel llm = new FakeChatModel(List.of(Map.of(
                "found", true, "answer", "x", "cited_chunk_ids", List.of("01-bienvenida.md#5"))));
        QueryTrace trace = queryService(retriever, llm).askTraced("q");
        assertThat(trace.retrieved()).extracting(chunk -> chunk.chunk().chunkId())
                .containsExactly("02.md#1", "01-bienvenida.md#5");
        assertThat(trace.citedChunks()).extracting(chunk -> chunk.chunk().chunkId())
                .containsExactly("01-bienvenida.md#5");
    }

    private static FaithfulnessJudge judge(ChatModel model, String judgeModel) {
        return new FaithfulnessJudge(model, prompts(), "v1", judgeModel);
    }

    private static EvalRunner runner(List<?> answers, List<?> verdicts) {
        FakeChatModel answersModel = new FakeChatModel(answers);
        FakeChatModel judgeModel = new FakeChatModel(verdicts);
        OneChunkRetriever retriever = new OneChunkRetriever();
        return new EvalRunner(
                new RegexPrivacyGuard(),
                retriever,
                queryService(retriever, answersModel),
                5,
                new FaithfulnessJudge(judgeModel, prompts(), "v1", "v1-judge"));
    }

    private static RagQueryService queryService(ChunkRetriever retriever, FakeChatModel llm) {
        PromptRepository prompts = prompts();
        return new RagQueryService(
                RagChatClients.create(llm, new RegexPrivacyGuard(), false, retriever, retriever, prompts),
                prompts,
                new RagRuntimeSettings("v2", "vector", 5, 0.58),
                1000);
    }

    private static PromptRepository prompts() {
        return new DictPrompts(Map.of(
                "judge_v1", JUDGE_TEMPLATE,
                "answer_v2", "{{context}} {{question}}"));
    }

    private static RetrievedChunk retrieved(String chunkId, String text) {
        Chunk chunk = new Chunk(chunkId, chunkId.split("#")[0], 0, "D > S", null, text);
        return new RetrievedChunk(chunk, "D", DocumentStatus.CURRENT, 0.8, null, 0.8);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> run(Map<String, Object> report, int index) {
        List<Map<String, Object>> questions = (List<Map<String, Object>>) report.get("questions");
        List<Map<String, Object>> runs = (List<Map<String, Object>>) questions.get(index).get("runs");
        return runs.getFirst();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> summary(Map<String, Object> report) {
        return (Map<String, Object>) report.get("summary");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Map<String, Object> parent, String key) {
        return (Map<String, Object>) parent.get(key);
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

    private static final class OneChunkRetriever implements ChunkRetriever {

        @Override
        public List<RetrievedChunk> retrieve(String question, int topK) {
            return List.of(SOURCE);
        }
    }

    private static final class OptionCapture implements ChatModel {

        private final FakeChatModel delegate;
        private final List<String> models = new ArrayList<>();

        private OptionCapture(FakeChatModel delegate) {
            this.delegate = delegate;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            ChatOptions options = prompt.getOptions();
            this.models.add(options == null ? null : options.getModel());
            return this.delegate.call(prompt);
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(call(prompt));
        }

        private List<String> models() {
            return new ArrayList<>(this.models);
        }
    }
}
