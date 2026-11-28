package es.clavei.coworkrag.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JsonTextsTest {

    @Test
    void unwrapsAMarkdownFence() {
        String fenced = """
                ```json
                {"found": true, "answer": "ok"}
                ```
                """;
        assertThat(JsonTexts.unwrap(fenced)).isEqualTo("{\"found\": true, \"answer\": \"ok\"}");
    }

    @Test
    void leavesRawJsonAlone() {
        assertThat(JsonTexts.unwrap("{\"found\": false}")).isEqualTo("{\"found\": false}");
    }

    @Test
    void extractsTheObjectFromPreamble() {
        assertThat(JsonTexts.unwrap("Sure:\n{\"found\": true}\n")).isEqualTo("{\"found\": true}");
    }

    @Test
    void emptyAndNullBecomeEmpty() {
        assertThat(JsonTexts.unwrap(null)).isEmpty();
        assertThat(JsonTexts.unwrap("   ")).isEmpty();
    }
}
