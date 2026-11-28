package es.clavei.coworkrag.evaluation;

import es.clavei.coworkrag.adapters.fake.FakeChatModel;
import es.clavei.coworkrag.adapters.privacy.RegexPrivacyGuard;
import es.clavei.coworkrag.application.RagQueryService;
import es.clavei.coworkrag.application.RagRuntimeSettings;
import es.clavei.coworkrag.domain.error.ConfigurationException;
import es.clavei.coworkrag.domain.error.ProviderTimeoutException;
import es.clavei.coworkrag.domain.model.Answer;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.model.Source;
import es.clavei.coworkrag.domain.port.ChunkRetriever;
import es.clavei.coworkrag.domain.port.PromptRepository;
import es.clavei.coworkrag.rag.advisor.RagChatClients;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EvaluationTest {

    private static final Path MAIN = Path.of("eval/datasets/main.json");
    private static final Path LEXICAL = Path.of("eval/datasets/lexical.json");
    private static final Path CONDITIONS = Path.of("eval/datasets/conditions.json");
    private static final String TEMPLATE = "{{context}} {{question}}";

    private static final EvalQuestion Q5 = new EvalQuestion(
            5, "trampa", "¿Extranjero?",
            List.of("03"), true,
            List.of(List.of("30 días", "30 dias")),
            List.of("10 días"),
            List.of("04"),
            true,
            List.of());

    private static final Map<String, Object> GOOD = Map.of(
            "found", true, "answer", "30 días naturales.", "cited_chunk_ids", List.of("03-remoto.md#4"));
    private static final Map<String, Object> BAD = Map.of(
            "found", true, "answer", "10 días.", "cited_chunk_ids", List.of("03-remoto.md#4"));

    @Test
    void evaluationSetMatchesTheSpec() {
        List<EvalQuestion> questions = EvalDatasets.loadQuestions(MAIN);
        assertThat(questions.stream().map(EvalQuestion::id)).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15);
        assertThat(questions.stream().filter(q -> "trampa".equals(q.category())).map(EvalQuestion::id))
                .containsExactly(4, 5, 6, 13, 14);
        assertThat(questions.stream().filter(q -> !q.expectedFound()).map(EvalQuestion::id))
                .containsExactly(13, 14);
        assertThat(questions.stream().filter(EvalQuestion::currentVersion).map(EvalQuestion::id))
                .containsExactly(3, 5, 6);
        assertThat(questions.stream().filter(q -> !q.expectedRedactions().isEmpty()).map(EvalQuestion::id))
                .containsExactly(15);
        for (EvalQuestion question : questions) {
            assertThat(question.expectedDocs().isEmpty()).isEqualTo(!question.expectedFound());
            assertThat(question.expectedContent().isEmpty()).isEqualTo(!question.expectedFound());
            assertThat(question.expectedContent()).allMatch(group -> !group.isEmpty());
        }
    }

    @Test
    void lexicalSetIsSeparateAndAnswerable() {
        List<EvalQuestion> questions = EvalDatasets.loadQuestions(LEXICAL);
        assertThat(questions.stream().map(EvalQuestion::id)).containsExactly(101, 102, 103, 104, 105, 106, 107, 108, 109);
        assertThat(questions.stream().map(EvalQuestion::category)).containsOnly("lexico");
        assertThat(questions).allMatch(q -> q.expectedFound() && !q.expectedDocs().isEmpty() && !q.expectedContent().isEmpty());
        assertThat(EvalDatasets.loadQuestions(MAIN).stream().map(EvalQuestion::id).toList())
                .doesNotContainAnyElementsOf(questions.stream().map(EvalQuestion::id).toList());
    }

    @Test
    void conditionsSetIsASeparateHeldOutSet() {
        List<EvalQuestion> questions = EvalDatasets.loadQuestions(CONDITIONS);
        assertThat(questions.stream().map(EvalQuestion::id)).containsExactly(201, 202, 203, 204, 205, 206, 207, 208);
        assertThat(questions.stream().map(EvalQuestion::category)).containsOnly("condicion");
        assertThat(questions).allMatch(q -> q.expectedFound() && !q.expectedDocs().isEmpty() && !q.expectedContent().isEmpty());
        List<Integer> others = new ArrayList<>();
        others.addAll(EvalDatasets.loadQuestions(MAIN).stream().map(EvalQuestion::id).toList());
        others.addAll(EvalDatasets.loadQuestions(LEXICAL).stream().map(EvalQuestion::id).toList());
        assertThat(others).doesNotContainAnyElementsOf(questions.stream().map(EvalQuestion::id).toList());
    }

    @Test
    void duplicatedIdsAreRejected(@TempDir Path temp) throws Exception {
        Path path = temp.resolve("q.json");
        String item = "{\"id\":1,\"category\":\"nominal\",\"question\":\"q\",\"expected_found\":false}";
        Files.writeString(path, "{\"questions\":[" + item + "," + item + "]}");
        assertThatThrownBy(() -> EvalDatasets.loadQuestions(path))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Duplicated question ids");
    }

    @Test
    void unknownFieldsAreRejected() {
        assertThatThrownBy(() -> EvalDatasets.parseQuestion(
                "{\"id\":1,\"category\":\"nominal\",\"question\":\"q\",\"expected_found\":true,\"expected_contnet\":[]}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown field");
    }

    @Test
    void docPrefixesAndRanks() {
        assertThat(Metrics.docMatches("02-politica-vacaciones.md", List.of("02"))).isTrue();
        assertThat(Metrics.docMatches("12-politica-licencias-y-permisos.pdf", List.of("1", "2"))).isFalse();
        assertThat(Metrics.firstHitRank(List.of("07-a.md", "03-b.md", "03-b.md"), List.of("03", "13"))).isEqualTo(2);
        assertThat(Metrics.firstHitRank(List.of("07-a.md"), List.of("03"))).isNull();
    }

    @Test
    void contentGroupsArePlainCaseInsensitiveSubstrings() {
        List<List<String>> groups = List.of(List.of("12 días", "12 dias"), List.of("hasta 5", "5 días"));
        assertThat(Metrics.contentMatches("Tienes 12 DIAS y puedes adelantar hasta 5.", groups)).isTrue();
        assertThat(Metrics.contentMatches("Tienes 12 días.", groups)).isFalse();
        assertThat(Metrics.contentMatches("Tienes 1[2] dias", List.of(List.of("1.2 dias")))).isFalse();
    }

    @Test
    void checkAnswerAllPass() {
        Map<String, Boolean> checks = Metrics.checkAnswer(
                Q5, answer(true, "Máximo 30 días naturales al año.", List.of("03-remoto.md"), List.of()));
        assertThat(checks.values()).allMatch(Boolean::booleanValue);
    }

    @Test
    void checkAnswerDetectsObsoleteFiguresAndDocuments() {
        Map<String, Boolean> checks = Metrics.checkAnswer(
                Q5, answer(true, "Antes eran 10 días, ahora 30 días.", List.of("03-remoto.md", "04-hibrido.md"), List.of()));
        assertThat(checks.get("content")).isTrue();
        assertThat(checks.get("sources")).isTrue();
        assertThat(checks.get("forbidden_content")).isFalse();
        assertThat(checks.get("forbidden_docs")).isFalse();
    }

    @Test
    void checkAnswerAbstentionAndRedactions() {
        EvalQuestion q13 = new EvalQuestion(
                13, "trampa", "¿Comedor?", List.of(), false, List.of(), List.of(), List.of(), false, List.of());
        assertThat(Metrics.checkAnswer(q13, answer(false, RagQueryService.NOT_FOUND_ANSWER, List.of(), List.of()))
                .values()).allMatch(Boolean::booleanValue);
        assertThat(Metrics.checkAnswer(q13, answer(true, "De 13 a 15 h", List.of("03-remoto.md"), List.of())).get("found"))
                .isFalse();
        EvalQuestion q15 = new EvalQuestion(
                15, "limite", "RFC", List.of("07"), true, List.of(List.of("15")), List.of(), List.of(), false, List.of("RFC"));
        assertThat(Metrics.checkAnswer(q15, answer(true, "El 15", List.of("07-faq.md"), List.of())).get("redactions"))
                .isFalse();
        assertThat(Metrics.checkAnswer(q15, answer(true, "El 15", List.of("07-faq.md"), List.of("RFC"))).get("redactions"))
                .isTrue();
    }

    @Test
    void runnerRepeatsAndDetectsUnstableQuestions() {
        List<Double> sleeps = new ArrayList<>();
        EvalRunner runner = runnerWith(List.of(GOOD, BAD, GOOD), sleeps);
        Map<String, Object> report = runner.run(List.of(Q5), 3, 0.5);
        @SuppressWarnings("unchecked")
        Map<String, Object> result = ((List<Map<String, Object>>) report.get("questions")).getFirst();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> runs = (List<Map<String, Object>>) result.get("runs");
        assertThat(runs.stream().map(run -> run.get("passed"))).containsExactly(true, false, true);
        assertThat(result.get("pass_rate")).isEqualTo(0.667);
        assertThat(result.get("stable")).isEqualTo(false);
        @SuppressWarnings("unchecked")
        Map<String, Object> retrieval = (Map<String, Object>) result.get("retrieval");
        assertThat(retrieval.get("retrieved_docs")).isEqualTo(List.of("03-remoto.md"));
        assertThat(retrieval.get("first_hit_rank")).isEqualTo(1);
        assertThat(sleeps).containsExactly(0.5, 0.5, 0.5);
        @SuppressWarnings("unchecked")
        Map<String, Object> summary = (Map<String, Object>) report.get("summary");
        assertThat(map(summary, "retrieval").get("hit_rate_at_k")).isEqualTo(Map.of("hits", 1, "total", 1, "rate", 1.0));
        assertThat(map(summary, "retrieval").get("mrr")).isEqualTo(1.0);
        assertThat(map(summary, "answers").get("runs_passed")).isEqualTo(Map.of("hits", 2, "total", 3, "rate", 0.667));
        assertThat(map(summary, "answers").get("current_version")).isEqualTo(Map.of("hits", 2, "total", 3, "rate", 0.667));
        assertThat(summary.get("unstable_questions")).isEqualTo(List.of(5));
        assertThat(summary.get("errors")).isEqualTo(0);
        assertThat(map(summary, "answers").get("found_correct")).isEqualTo(Map.of("hits", 3, "total", 3, "rate", 1.0));
        assertThat(map(summary, "answers").get("content_correct")).isEqualTo(Map.of("hits", 2, "total", 3, "rate", 0.667));
        assertThat(map(summary, "faithfulness").get("judged")).isEqualTo(0);
        assertThat(map(summary, "faithfulness").get("mean_score")).isNull();
    }

    @Test
    void summarizeMatchesPythonOnTheSameInputReport() {
        Map<String, Object> summary = EvalRunner.summarize(List.of(pythonRepeatResult()));
        assertThat(map(summary, "retrieval")).isEqualTo(Map.of(
                "hit_rate_at_k", Map.of("hits", 1, "total", 1, "rate", 1.0),
                "mrr", 1.0,
                "mean_ms", 12.5));
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("runs_passed", ratio(2, 3, 0.667));
        answers.put("found_correct", ratio(3, 3, 1.0));
        answers.put("content_correct", ratio(2, 3, 0.667));
        answers.put("abstention", ratio(0, 0, null));
        answers.put("current_version", ratio(2, 3, 0.667));
        answers.put("privacy", ratio(0, 0, null));
        assertThat(map(summary, "answers")).isEqualTo(answers);
        Map<String, Object> faithfulness = new LinkedHashMap<>();
        faithfulness.put("judged", 0);
        faithfulness.put("mean_score", null);
        faithfulness.put("with_unsupported_claims", List.of());
        faithfulness.put("judge_errors", 0);
        assertThat(map(summary, "faithfulness")).isEqualTo(faithfulness);
        assertThat(summary.get("unstable_questions")).isEqualTo(List.of(5));
        assertThat(summary.get("errors")).isEqualTo(0);
    }

    @Test
    void runnerRecordsErrorsAndGoesOn() {
        EvalRunner runner = runnerWith(List.of(new ProviderTimeoutException("lento"), GOOD), List.of());
        Map<String, Object> report = runner.run(List.of(Q5), 2);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> runs =
                (List<Map<String, Object>>) ((List<Map<String, Object>>) report.get("questions")).getFirst().get("runs");
        assertThat(runs.getFirst()).isEqualTo(Map.of("error", "ProviderTimeoutException: lento", "passed", false));
        assertThat(runs.get(1).get("passed")).isEqualTo(true);
        assertThat(map(report, "summary").get("errors")).isEqualTo(1);
    }

    @Test
    void runnerMasksTheQuestionBeforeMeasuringRetrieval() {
        StubRetriever retriever = new StubRetriever();
        EvalRunner runner = runnerWith(List.of(GOOD), List.of(), retriever);
        runner.run(List.of(Q5.withQuestion("Mi RFC es GODE561231GR8, ¿extranjero?")), 1);
        assertThat(retriever.questions).noneMatch(asked -> asked.contains("GODE561231GR8"));
    }

    @Test
    void formatSummaryListsEveryQuestion() {
        EvalRunner runner = runnerWith(List.of(GOOD, GOOD), List.of());
        String text = EvalRunner.formatSummary(runner.run(List.of(Q5, Q5.withId(6)), 1));
        assertThat(text).contains("hit rate 2/2 (1.00) · MRR 1.0");
        assertThat(text).contains("correctas 2/2 (1.00)");
        assertThat(text).contains(" 5  trampa     1/1   sí       1");
        assertThat(text).contains("Inestables: ninguna · Errores: 0");
    }

    @Test
    void runnerMeasuresRetrievalTimeAndSupportsRetrievalOnly() {
        Iterator<Double> ticks = List.of(1.0, 1.25, 2.0, 2.5).iterator();
        StubRetriever retriever = new StubRetriever();
        FakeChatModel llm = new FakeChatModel(List.of());
        RagQueryService query = queryService(retriever, llm);
        EvalRunner runner = new EvalRunner(
                new RegexPrivacyGuard(), retriever, query, 5, delay -> { }, ticks::next);
        Map<String, Object> report = runner.run(List.of(Q5, Q5.withId(6)), 0);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> questions = (List<Map<String, Object>>) report.get("questions");
        assertThat(questions.stream().map(q -> map(q, "retrieval").get("duration_ms")))
                .containsExactly(250.0, 500.0);
        assertThat(map(map(report, "summary"), "retrieval").get("mean_ms")).isEqualTo(375.0);
        assertThat(map(map(report, "summary"), "answers").get("runs_passed"))
                .isEqualTo(ratio(0, 0, null));
        assertThat(llm.prompts()).isEmpty();
        assertThat(EvalRunner.formatSummary(report)).contains("media 375.0 ms");
    }

    private static Map<String, Object> pythonRepeatResult() {
        Map<String, Boolean> goodChecks = Map.of(
                "found", true, "content", true, "forbidden_content", true,
                "sources", true, "forbidden_docs", true, "redactions", true);
        Map<String, Boolean> badChecks = Map.of(
                "found", true, "content", false, "forbidden_content", false,
                "sources", true, "forbidden_docs", true, "redactions", true);
        Map<String, Object> good = Map.of("found", true, "answer", "30 días naturales.",
                "source_docs", List.of("03-remoto.md"), "redactions", List.of(),
                "checks", goodChecks, "passed", true);
        Map<String, Object> bad = Map.of("found", true, "answer", "10 días.",
                "source_docs", List.of("03-remoto.md"), "redactions", List.of(),
                "checks", badChecks, "passed", false);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", 5);
        result.put("category", "trampa");
        result.put("question", "¿Extranjero?");
        result.put("expected_docs", List.of("03"));
        result.put("expected_found", true);
        result.put("current_version", true);
        result.put("expected_redactions", List.of());
        result.put("retrieval", Map.of("retrieved_docs", List.of("03-remoto.md"), "first_hit_rank", 1, "duration_ms", 12.5));
        result.put("runs", List.of(good, bad, good));
        result.put("pass_rate", 0.667);
        result.put("stable", false);
        return result;
    }

    private static Answer answer(boolean found, String text, List<String> docs, List<String> redactions) {
        List<Source> sources = docs.stream()
                .map(doc -> new Source(doc, "t", "s", null, doc + "#0", "x", DocumentStatus.CURRENT))
                .toList();
        return new Answer("r", found, text, sources, redactions);
    }

    private static EvalRunner runnerWith(List<?> replies, List<Double> sleeps) {
        return runnerWith(replies, sleeps, new StubRetriever());
    }

    private static EvalRunner runnerWith(List<?> replies, List<Double> sleeps, StubRetriever retriever) {
        FakeChatModel llm = new FakeChatModel(replies);
        RagQueryService query = queryService(retriever, llm);
        return new EvalRunner(
                new RegexPrivacyGuard(), retriever, query, 5, sleeps::add, () -> System.nanoTime() / 1_000_000_000.0);
    }

    private static Map<String, Object> ratio(int hits, int total, Double rate) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("hits", hits);
        map.put("total", total);
        map.put("rate", rate);
        return map;
    }

    private static RagQueryService queryService(ChunkRetriever retriever, FakeChatModel llm) {
        PromptRepository prompts = new DictPrompts(Map.of("answer_v2", TEMPLATE));
        return new RagQueryService(
                RagChatClients.create(llm, new RegexPrivacyGuard(), false, retriever, retriever, prompts),
                prompts,
                new RagRuntimeSettings("v2", "vector", 5, 0.58),
                1000);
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

    private static final class StubRetriever implements ChunkRetriever {

        private final List<String> questions = new ArrayList<>();

        @Override
        public List<RetrievedChunk> retrieve(String question, int topK) {
            this.questions.add(question);
            Chunk chunk = new Chunk(
                    "03-remoto.md#4", "03-remoto.md", 4, "R > E", null,
                    "Documento: R\nSección: R > E\n\nMáximo 30 días naturales.");
            return List.of(new RetrievedChunk(chunk, "R", DocumentStatus.CURRENT, 0.75, null, 0.75));
        }
    }
}
