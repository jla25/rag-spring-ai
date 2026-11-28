package es.clavei.coworkrag.evaluation;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * README y ARCHITECTURE citan las métricas de {@code eval/results/}. Sin red.
 */
class DocumentationFiguresTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    @Test
    void readmeAndArchitectureCiteMeasuredReports() throws Exception {
        String docs = Files.readString(Path.of("README.md")) + Files.readString(Path.of("ARCHITECTURE.md"));
        Map<String, Object> main = read("eval/results/faithfulness-vector-v3.json");
        Map<String, Object> lexical = read("eval/results/lexical-faithfulness-vector-v3.json");
        Map<String, Object> conditions = read("eval/results/conditions-faithfulness-vector-v3.json");
        Map<String, Object> calibration = read("eval/results/calibration-gemini.json");
        Map<String, Object> anthropic = read("eval/results/anthropic-main.json");

        assertCited(docs, "eval/results/faithfulness-vector-v3.json", faith(main), "0.963");
        assertCited(docs, "eval/results/lexical-faithfulness-vector-v3.json", faith(lexical), "0.944");
        assertCited(docs, "eval/results/conditions-faithfulness-vector-v3.json", faith(conditions), "0.861");
        assertCited(docs, "eval/results/anthropic-main.json", faith(anthropic), "0.969");
        String proposed = format(number(calibration.get("proposed_threshold")));
        assertThat(proposed).isEqualTo("0.586");
        assertThat(docs).contains("eval/results/calibration-gemini.json");
        assertThat(docs).contains(proposed);
    }

    private static void assertCited(String docs, String report, double score, String printed) {
        assertThat(format(score)).isEqualTo(printed);
        assertThat(docs).contains(report);
        assertThat(docs).contains(printed);
    }

    private static Map<String, Object> read(String path) throws Exception {
        return MAPPER.readValue(Files.readString(Path.of(path)), MAP);
    }

    @SuppressWarnings("unchecked")
    private static double faith(Map<String, Object> report) {
        Map<String, Object> summary = (Map<String, Object>) report.get("summary");
        Map<String, Object> faithfulness = (Map<String, Object>) summary.get("faithfulness");
        return number(faithfulness.get("mean_score"));
    }

    private static double number(Object value) {
        return ((Number) value).doubleValue();
    }

    private static String format(double value) {
        return String.format(java.util.Locale.US, "%.3f", value);
    }
}
