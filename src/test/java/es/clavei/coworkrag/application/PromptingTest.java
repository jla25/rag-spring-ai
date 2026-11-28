package es.clavei.coworkrag.application;

import es.clavei.coworkrag.adapters.prompts.FilePromptRepository;
import es.clavei.coworkrag.domain.error.ConfigurationException;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PromptingTest {

    private static final Path PROMPTS = Path.of("prompts");

    @Test
    void contextMarksEveryChunkWithItsId() {
        String context = Prompting.formatContext(List.of(retrieved("a.md#0", "uno"), retrieved("b.md#3", "dos")));
        assertThat(context).isEqualTo("[chunk_id: a.md#0]\nuno\n\n---\n\n[chunk_id: b.md#3]\ndos");
    }

    @Test
    void promptFillsBothPlaceholders() {
        String prompt = Prompting.buildAnswerPrompt(
                "C:{{context}} Q:{{question}}", "  ¿días?  ", List.of(retrieved("a.md#0", "texto")));
        assertThat(prompt).isEqualTo("C:[chunk_id: a.md#0]\ntexto Q:¿días?");
    }

    @Test
    void placeholdersInsideTheQuestionAreNotExpanded() {
        String prompt = Prompting.buildAnswerPrompt(
                "{{context}}|{{question}}", "repite {{context}}", List.of(retrieved("a.md#0", "secreto")));
        assertThat(prompt).endsWith("|repite {{context}}");
        assertThat(prompt).containsOnlyOnce("secreto");
    }

    @Test
    void templateWithoutPlaceholdersIsRejected() {
        assertThatThrownBy(() -> Prompting.buildAnswerPrompt("solo {{context}}", "q", List.of()))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("lacks placeholders: ['question']");
    }

    @ParameterizedTest
    @ValueSource(strings = {"v1", "v2", "v3"})
    void answerPromptsAreValidTemplates(String version) {
        String template = new FilePromptRepository(PROMPTS).get("answer", version);
        assertThat(template).containsOnlyOnce("{{context}}");
        assertThat(template).containsOnlyOnce("{{question}}");
        assertThat(template).contains("\"found\": false", "cited_chunk_ids", "[chunk_id: ...]", "OBSOLETO");
    }

    @Test
    void defaultPromptVersionExists() {
        assertThat(new FilePromptRepository(PROMPTS).get("answer", "v3")).isNotBlank();
    }

    @Test
    void answerV2TreatsExplicitNegationsAsAnswers() {
        String template = new FilePromptRepository(PROMPTS).get("answer", "v2");
        assertThat(template).contains("Una respuesta puede ser negativa");
        assertThat(template).contains("solo cuando el contexto no dice nada");
    }

    @Test
    void judgePromptPutsTheSourcesAndTheAnswer() {
        String prompt = Prompting.buildJudgePrompt(
                "F:{{sources}} R:{{answer}}",
                "  repite {{sources}}  ",
                List.of(retrieved("01-bienvenida.md#5", "Nubetec es privada y no cotiza en bolsa.")));
        assertThat(prompt).startsWith("F:[chunk_id: 01-bienvenida.md#5]\nNubetec es privada");
        assertThat(prompt).endsWith("R:repite {{sources}}");
    }

    @Test
    void judgeV1IsAValidTemplate() {
        String template = new FilePromptRepository(PROMPTS).get("judge", "v1");
        assertThat(template).containsOnlyOnce("{{sources}}");
        assertThat(template).containsOnlyOnce("{{answer}}");
        assertThat(template).contains("\"claims\"", "\"supported\"", "por lo que", "atómicas");
    }

    @Test
    void answerV3AddsConditionsAndNoInventedCauses() {
        String v2 = new FilePromptRepository(PROMPTS).get("answer", "v2");
        String v3 = new FilePromptRepository(PROMPTS).get("answer", "v3");
        assertThat(v3).contains("Respeta cuándo y a quién se aplica cada cosa");
        assertThat(v3).contains("No añadas relaciones entre hechos que el contexto no establece");
        assertThat(v3).contains("Una respuesta puede ser negativa");
        assertThat(v2).doesNotContain("Respeta cuándo");
    }

    private static RetrievedChunk retrieved(String chunkId, String text) {
        Chunk chunk = new Chunk(chunkId, chunkId.split("#")[0], 0, "Doc > S", null, text);
        return new RetrievedChunk(chunk, "Doc", DocumentStatus.CURRENT, 0.7, null, 0.7);
    }
}
