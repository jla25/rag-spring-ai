package es.clavei.coworkrag.evaluation;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EvalCompareTest {

    @Test
    void subtractsBMinusA() {
        Map<String, Object> a = report("one", 1.0, 0.9, true, 1);
        Map<String, Object> b = report("two", 0.5, 1.0, false, 2);
        Map<String, Object> diff = EvalCompare.diff(a, b);
        assertThat(diff.get("a")).isEqualTo(Map.of("label", "one"));
        assertThat(diff.get("b")).isEqualTo(Map.of("label", "two"));
        @SuppressWarnings("unchecked")
        Map<String, Object> metrics = (Map<String, Object>) diff.get("metrics");
        assertThat(metrics.get("mrr")).isEqualTo(Map.of("a", 1.0, "b", 0.5, "delta", -0.5));
        assertThat(metrics.get("faithfulness")).isEqualTo(Map.of("a", 0.9, "b", 1.0, "delta", 0.1));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> questions = (List<Map<String, Object>>) diff.get("questions");
        assertThat(questions).hasSize(1);
        assertThat(questions.getFirst().get("id")).isEqualTo(1);
        assertThat(questions.getFirst().get("pass_rate")).isEqualTo(Map.of("a", 1.0, "b", 0.0, "delta", -1.0));
        assertThat(questions.getFirst().get("first_hit_rank")).isEqualTo(Map.of("a", 1.0, "b", 2.0, "delta", 1.0));
    }

    private static Map<String, Object> report(String label, double mrr, double faith, boolean passed, int rank) {
        return Map.of(
                "label", label,
                "summary", Map.of(
                        "retrieval", Map.of(
                                "hit_rate_at_k", Map.of("hits", 1, "total", 1, "rate", 1.0),
                                "mrr", mrr),
                        "answers", Map.of(
                                "runs_passed", Map.of("hits", passed ? 1 : 0, "total", 1, "rate", passed ? 1.0 : 0.0),
                                "abstention", Map.of("hits", 0, "total", 0),
                                "current_version", Map.of("hits", 0, "total", 0),
                                "privacy", Map.of("hits", 0, "total", 0)),
                        "faithfulness", Map.of("mean_score", faith)),
                "questions", List.of(Map.of(
                        "id", 1,
                        "stable", passed,
                        "pass_rate", passed ? 1.0 : 0.0,
                        "retrieval", Map.of("first_hit_rank", rank),
                        "runs", List.of(Map.of("passed", passed)))));
    }
}
