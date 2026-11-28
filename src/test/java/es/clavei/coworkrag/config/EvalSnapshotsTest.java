package es.clavei.coworkrag.config;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class EvalSnapshotsTest {

    @Test
    void blankJudgeModelOnTheFakeProfileMarksSelfEvaluation() {
        Map<String, Object> config = EvalSnapshots.take(fake(), properties("  "), "v3", "vector", 5, 0.0, true);

        assertThat(config.get("self_evaluation")).isEqualTo("autoevaluación");
        assertThat(config.get("judge_model")).isNull();
        assertThat(config.get("llm_provider")).isEqualTo("fake");
        assertThat(config.get("embeddings_provider")).isEqualTo("fake");
        assertThat(config.get("embeddings_model")).isEqualTo("bag-of-words");
        assertThat(config.get("embeddings_dimension")).isEqualTo(8);
        assertThat(config.get("application_version")).isEqualTo("0.1.0-SNAPSHOT");
    }

    @Test
    void namedJudgeModelIsNotSelfEvaluation() {
        Map<String, Object> config = EvalSnapshots.take(
                fake(), properties("gemini-3.8-flash"), "v3", "vector", 5, 0.0, true);

        assertThat(config).doesNotContainKey("self_evaluation");
        assertThat(config.get("judge_model")).isEqualTo("gemini-3.8-flash");
        assertThat(config.get("judge_prompt_version")).isEqualTo("v1");
    }

    @Test
    void withoutAJudgeTheJudgeFieldsStayNull() {
        Map<String, Object> config = EvalSnapshots.take(
                fake(), properties("gemini-3.8-flash"), "v3", "vector", 5, 0.0, false);

        assertThat(config).doesNotContainKey("self_evaluation");
        assertThat(config.get("judge_model")).isNull();
        assertThat(config.get("judge_prompt_version")).isNull();
    }

    private static MockEnvironment fake() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("fake");
        return environment;
    }

    private static RagProperties properties(String judgeModel) {
        return new RagProperties(
                "docs",
                "prompts",
                "eval/datasets",
                new RagProperties.Chunking(500, 50),
                new RagProperties.Retrieval(RagProperties.Retrieval.Mode.VECTOR, 5, 60, false),
                new RagProperties.Embedding(8, 0.0),
                new RagProperties.Generation("v3", Duration.ofSeconds(30)),
                new RagProperties.Privacy(false),
                new RagProperties.Eval(judgeModel, "v1", 1, Duration.ZERO),
                new RagProperties.Api(null, 1000));
    }
}
