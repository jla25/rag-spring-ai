package es.clavei.coworkrag.adapters.fake;

import es.clavei.coworkrag.domain.error.InvalidLlmOutputException;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.Prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FakeChatModelTest {

    @Test
    void defaultModeCitesTheFirstChunkId() {
        FakeChatModel model = new FakeChatModel();
        String prompt = "[chunk_id: a.md#0]\nuno\n\n---\n\n[chunk_id: b.md#1]\ndos";
        String text = model.call(new Prompt(prompt)).getResult().getOutput().getText();
        assertThat(text).contains("\"found\":true");
        assertThat(text).contains("a.md#0");
        assertThat(text).doesNotContain("b.md#1");
        assertThat(model.callCount()).isEqualTo(1);
        assertThat(model.prompts()).containsExactly(prompt);
    }

    @Test
    void defaultModeWithoutMarkersIsNotFound() {
        FakeChatModel model = new FakeChatModel();
        String text = model.call(new Prompt("sin marcas")).getResult().getOutput().getText();
        assertThat(text).contains("\"found\":false");
        assertThat(text).contains("\"cited_chunk_ids\":[]");
    }

    @Test
    void scriptedMapIsSerializedAsJson() {
        FakeChatModel model = new FakeChatModel(List.of(Map.of(
                "found", true, "answer", "12 días.", "cited_chunk_ids", List.of("02.md#1"))));
        String text = model.call(new Prompt("q")).getResult().getOutput().getText();
        assertThat(text).contains("12 días.");
        assertThat(text).contains("02.md#1");
    }

    @Test
    void scriptedExceptionIsThrownAfterRecordingThePrompt() {
        FakeChatModel model = new FakeChatModel(List.of(new InvalidLlmOutputException("roto")));
        assertThatThrownBy(() -> model.call(new Prompt("q")))
                .isInstanceOf(InvalidLlmOutputException.class)
                .hasMessage("roto");
        assertThat(model.prompts()).containsExactly("q");
        assertThat(model.callCount()).isEqualTo(1);
    }

    @Test
    void exhaustedScriptFailsClearly() {
        FakeChatModel model = new FakeChatModel(List.of());
        assertThatThrownBy(() -> model.call(new Prompt("q")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no scripted replies left");
    }
}
