package es.clavei.coworkrag.config;

import java.time.Duration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Único lector de la configuración {@code rag}. Lo registra {@link RagConfiguration}.
 */
@ConfigurationProperties("rag")
@Validated
public record RagProperties(
        String docsPath,
        String promptsPath,
        String datasetsPath,
        @Valid @NotNull Chunking chunking,
        @Valid @NotNull Retrieval retrieval,
        @Valid @NotNull Embedding embedding,
        @Valid @NotNull Generation generation,
        @Valid @NotNull Privacy privacy,
        @Valid @NotNull Eval eval,
        @Valid @NotNull Api api) {

    public record Chunking(@Min(1) int maxTokens, @Min(0) int overlapTokens) {
    }

    public record Retrieval(
            @NotNull Mode mode,
            @Min(1) int topK,
            @Min(0) int rrfK,
            boolean includeObsolete) {

        public enum Mode {
            VECTOR,
            HYBRID
        }
    }

    public record Embedding(@Min(1) int dimension, Double similarityThreshold) {
    }

    public record Generation(@NotNull String promptVersion, @NotNull Duration timeout) {
    }

    public record Privacy(boolean enabled) {
    }

    public record Eval(
            String judgeModel,
            @NotNull String judgePromptVersion,
            @Min(0) int defaultRepeats,
            @NotNull Duration delayBetweenCalls) {
    }

    public record Api(String key, @Min(1) int maxQuestionChars) {
    }
}
