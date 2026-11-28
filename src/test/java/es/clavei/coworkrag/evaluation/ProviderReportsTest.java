package es.clavei.coworkrag.evaluation;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El informe de Anthropic usa embeddings Gemini. Sin red. Sin umbral de aprobado.
 */
class ProviderReportsTest {

    @Test
    void anthropicReportUsesGeminiEmbeddings() throws Exception {
        Map<String, Object> report = JsonMapper.builder().build().readValue(
                Files.readString(Path.of("eval/results/anthropic-main.json")),
                new TypeReference<Map<String, Object>>() {
                });
        assertThat(report.get("label")).isEqualTo("anthropic-main");
        assertThat((List<?>) report.get("questions")).hasSize(15);
        @SuppressWarnings("unchecked")
        Map<String, Object> config = (Map<String, Object>) report.get("config");
        assertThat(config.get("llm_provider")).isEqualTo("anthropic");
        assertThat(config.get("embeddings_provider")).isEqualTo("google-genai");
        assertThat(config.get("embeddings_model")).isEqualTo("gemini-embedding-001");
        assertThat(((Number) config.get("embeddings_dimension")).intValue()).isEqualTo(768);
        assertThat(((Number) config.get("similarity_threshold")).doubleValue()).isEqualTo(0.58);
    }
}
