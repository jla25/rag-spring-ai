package es.clavei.coworkrag.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import es.clavei.coworkrag.domain.error.ConfigurationException;

import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Reglas de coherencia de la sección 9.4 que pueden comprobarse sin base de datos
 * ni llamada a un proveedor. La sonda de dimensión y la marca de autoevaluación
 * quedan fuera: fases 1.6 y 3.
 */
public final class RagConfigurationCheck {

    private static final Set<String> PROVIDER_PROFILES = Set.of(
            "fake", "gemini", "openai", "anthropic", "local");

    private RagConfigurationCheck() {
    }

    public static void verify(ConfigurableEnvironment environment) {
        requireOverlap(environment);
        requirePrompts(environment);
        List<String> providers = activeProviders(environment);
        if (providers.size() > 1) {
            throw new ConfigurationException(
                    "profiles " + String.join(" and ", providers) + " are both active");
        }
        if (providers.contains("fake")) {
            return;
        }
        requireThreshold(environment);
        requireModels(environment);
    }

    private static void requireOverlap(ConfigurableEnvironment environment) {
        Integer maxTokens = environment.getProperty("rag.chunking.max-tokens", Integer.class);
        Integer overlapTokens = environment.getProperty("rag.chunking.overlap-tokens", Integer.class);
        if (maxTokens == null || overlapTokens == null || overlapTokens >= maxTokens) {
            throw new ConfigurationException("overlap-tokens must be less than max-tokens");
        }
    }

    private static void requirePrompts(ConfigurableEnvironment environment) {
        String promptsPath = environment.getProperty("rag.prompts-path");
        String answerVersion = environment.getProperty("rag.generation.prompt-version");
        String judgeVersion = environment.getProperty("rag.eval.judge-prompt-version");
        if (isBlank(promptsPath) || isBlank(answerVersion) || isBlank(judgeVersion)) {
            throw new ConfigurationException("prompts-path is required");
        }
        requireFile(Path.of(promptsPath), "answer_" + answerVersion + ".md");
        requireFile(Path.of(promptsPath), "judge_" + judgeVersion + ".md");
    }

    private static void requireFile(Path directory, String fileName) {
        if (!Files.isRegularFile(directory.resolve(fileName))) {
            throw new ConfigurationException("missing prompt file: " + fileName);
        }
    }

    private static List<String> activeProviders(ConfigurableEnvironment environment) {
        List<String> providers = new ArrayList<>();
        for (String profile : environment.getActiveProfiles()) {
            if (PROVIDER_PROFILES.contains(profile)) {
                providers.add(profile);
            }
        }
        return providers;
    }

    private static void requireThreshold(ConfigurableEnvironment environment) {
        String raw = environment.getProperty("rag.embedding.similarity-threshold");
        if (isBlank(raw)) {
            throw new ConfigurationException("similarity-threshold is required outside the fake profile");
        }
        double value;
        try {
            value = Double.parseDouble(raw.trim());
        }
        catch (NumberFormatException ex) {
            throw new ConfigurationException("similarity-threshold is required outside the fake profile");
        }
        if (value <= 0 || value > 1) {
            throw new ConfigurationException("similarity-threshold is required outside the fake profile");
        }
    }

    private static void requireModels(ConfigurableEnvironment environment) {
        String chat = environment.getProperty("spring.ai.model.chat");
        if (isBlank(chat) || "none".equals(chat)) {
            throw new ConfigurationException("spring.ai.model.chat is required outside the fake profile");
        }
        String embeddingText = environment.getProperty("spring.ai.model.embedding.text");
        if (isBlank(embeddingText) || "none".equals(embeddingText)) {
            throw new ConfigurationException(
                    "spring.ai.model.embedding.text is required outside the fake profile");
        }
        requireText(environment, chatModelProperty(chat));
        requireText(environment, embeddingModelProperty(embeddingText));
    }

    private static String chatModelProperty(String chat) {
        return switch (chat) {
            case "google-genai" -> "spring.ai.google.genai.chat.model";
            case "openai" -> "spring.ai.openai.chat.model";
            case "anthropic" -> "spring.ai.anthropic.chat.model";
            case "ollama" -> "spring.ai.ollama.chat.model";
            default -> throw new ConfigurationException(
                    "spring.ai.model.chat is required outside the fake profile");
        };
    }

    private static String embeddingModelProperty(String embeddingText) {
        return switch (embeddingText) {
            case "google-genai" -> "spring.ai.google.genai.embedding.text.model";
            case "openai" -> "spring.ai.openai.embedding.model";
            case "ollama" -> "spring.ai.ollama.embedding.model";
            case "anthropic" -> throw new ConfigurationException("anthropic has no embedding model");
            default -> throw new ConfigurationException(
                    "spring.ai.model.embedding.text is required outside the fake profile");
        };
    }

    private static void requireText(ConfigurableEnvironment environment, String property) {
        if (isBlank(environment.getProperty(property))) {
            throw new ConfigurationException(property + " is required outside the fake profile");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
