package es.clavei.coworkrag.config;

import java.nio.file.Files;
import java.nio.file.Path;

import es.clavei.coworkrag.domain.error.ConfigurationException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RagConfigurationCheckTest {

    @TempDir
    Path prompts;

    @Test
    void overlapEqualToMaxIsRejected() throws Exception {
        MockEnvironment environment = baseEnvironment();
        environment.setProperty("rag.chunking.overlap-tokens", "500");

        assertThatThrownBy(() -> RagConfigurationCheck.verify(environment))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("overlap-tokens");
    }

    @Test
    void fakeAllowsMissingThreshold() throws Exception {
        MockEnvironment environment = baseEnvironment();
        environment.setActiveProfiles("fake");

        assertThatCode(() -> RagConfigurationCheck.verify(environment)).doesNotThrowAnyException();
    }

    @Test
    void geminiRejectsMissingThreshold() throws Exception {
        MockEnvironment environment = geminiEnvironment(false);

        assertThatThrownBy(() -> RagConfigurationCheck.verify(environment))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("similarity-threshold");
    }

    @Test
    void geminiRejectsBlankThreshold() throws Exception {
        MockEnvironment environment = geminiEnvironment(true);
        environment.setProperty("rag.embedding.similarity-threshold", " ");

        assertThatThrownBy(() -> RagConfigurationCheck.verify(environment))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("similarity-threshold");
    }

    @Test
    void missingJudgePromptNamesTheFile() throws Exception {
        MockEnvironment environment = baseEnvironment();
        environment.setActiveProfiles("fake");
        Files.delete(this.prompts.resolve("judge_v1.md"));

        assertThatThrownBy(() -> RagConfigurationCheck.verify(environment))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("judge_v1.md");
    }

    private MockEnvironment baseEnvironment() throws Exception {
        Files.writeString(this.prompts.resolve("answer_v3.md"), "answer");
        Files.writeString(this.prompts.resolve("judge_v1.md"), "judge");
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("rag.chunking.max-tokens", "500");
        environment.setProperty("rag.chunking.overlap-tokens", "50");
        environment.setProperty("rag.prompts-path", this.prompts.toString());
        environment.setProperty("rag.generation.prompt-version", "v3");
        environment.setProperty("rag.eval.judge-prompt-version", "v1");
        return environment;
    }

    private MockEnvironment geminiEnvironment(boolean withThreshold) throws Exception {
        MockEnvironment environment = baseEnvironment();
        environment.setActiveProfiles("gemini");
        if (withThreshold) {
            environment.setProperty("rag.embedding.similarity-threshold", "0.58");
        }
        environment.setProperty("spring.ai.model.chat", "google-genai");
        environment.setProperty("spring.ai.model.embedding.text", "google-genai");
        environment.setProperty("spring.ai.google.genai.chat.model", "gemini-3.5-flash-lite");
        environment.setProperty("spring.ai.google.genai.embedding.text.model", "gemini-embedding-001");
        return environment;
    }
}
