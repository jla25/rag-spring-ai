package es.clavei.coworkrag.evaluation;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** El umbral medido con Gemini cae en el intervalo de la fila 3.5. Sin red. */
class CalibrationCriteriaTest {

    @Test
    void geminiProposedThresholdIsInRange() throws Exception {
        Map<String, Object> report = JsonMapper.builder().build().readValue(
                Files.readString(Path.of("eval/results/calibration-gemini.json")),
                new TypeReference<Map<String, Object>>() {
                });
        double proposed = ((Number) report.get("proposed_threshold")).doubleValue();
        assertThat(proposed).isBetween(0.552, 0.641);
        assertThat(report.get("embeddings_provider")).isEqualTo("google-genai");
        assertThat(report.get("embeddings_model")).isEqualTo("gemini-embedding-001");
    }
}
