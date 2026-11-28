package es.clavei.coworkrag.config;

import es.clavei.coworkrag.CoworkRagApplication;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.env.Environment;

/** Foto de configuración de una ejecución. Solo la lee {@code config}. */
public final class EvalSnapshots {

    private EvalSnapshots() {
    }

    public static Map<String, Object> take(
            Environment environment,
            RagProperties properties,
            String promptVersion,
            String retrievalMode,
            int topK,
            Double similarityThreshold,
            boolean judge) {
        String chatModel = chatModel(environment);
        String judgeModel = blankToNull(properties.eval().judgeModel());
        boolean selfEvaluation = judge && judgeModel == null;
        EmbeddingIdentity embeddings = embeddings(environment, properties.embedding().dimension());
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("llm_provider", provider(environment));
        config.put("llm_model", chatModel);
        config.put("embeddings_provider", embeddings.provider());
        config.put("embeddings_model", embeddings.model());
        config.put("embeddings_dimension", embeddings.dimension());
        config.put("retrieval_mode", retrievalMode);
        config.put("top_k", topK);
        config.put("similarity_threshold", similarityThreshold);
        config.put("prompt_version", promptVersion);
        config.put("judge_model", judge ? (judgeModel == null ? chatModel : judgeModel) : null);
        config.put("judge_prompt_version", judge ? properties.eval().judgePromptVersion() : null);
        config.put("include_obsolete", properties.retrieval().includeObsolete());
        config.put("privacy_guard_enabled", properties.privacy().enabled());
        config.put("application_version", applicationVersion());
        if (selfEvaluation) {
            config.put("self_evaluation", "autoevaluación");
        }
        return config;
    }

    private static String provider(Environment environment) {
        for (String name : List.of("fake", "gemini", "openai", "anthropic", "local")) {
            if (environment.matchesProfiles(name)) {
                return name;
            }
        }
        return "unknown";
    }

    private static String chatModel(Environment environment) {
        if (environment.matchesProfiles("fake")) {
            return null;
        }
        String chat = environment.getProperty("spring.ai.model.chat");
        if (chat == null) {
            return null;
        }
        String property = switch (chat) {
            case "google-genai" -> "spring.ai.google.genai.chat.model";
            case "openai" -> "spring.ai.openai.chat.model";
            case "anthropic" -> "spring.ai.anthropic.chat.model";
            case "ollama" -> "spring.ai.ollama.chat.model";
            default -> null;
        };
        return property == null ? null : blankToNull(environment.getProperty(property));
    }

    private static EmbeddingIdentity embeddings(Environment environment, int dimension) {
        if (environment.matchesProfiles("fake")) {
            return new EmbeddingIdentity("fake", "bag-of-words", dimension);
        }
        if ("google-genai".equals(environment.getProperty("spring.ai.model.embedding.text"))) {
            return new EmbeddingIdentity(
                    "google-genai",
                    text(environment, "spring.ai.google.genai.embedding.text.model", "gemini-embedding-001"),
                    dimension);
        }
        if ("openai".equals(environment.getProperty("spring.ai.model.embedding"))) {
            return new EmbeddingIdentity(
                    "openai",
                    text(environment, "spring.ai.openai.embedding.model", "unknown"),
                    dimension);
        }
        if ("ollama".equals(environment.getProperty("spring.ai.model.embedding"))) {
            return new EmbeddingIdentity(
                    "ollama",
                    text(environment, "spring.ai.ollama.embedding.model", "unknown"),
                    dimension);
        }
        return new EmbeddingIdentity("unknown", "unknown", dimension);
    }

    private static String applicationVersion() {
        String version = CoworkRagApplication.class.getPackage().getImplementationVersion();
        if (version == null || version.isBlank()) {
            return "0.1.0-SNAPSHOT";
        }
        return version;
    }

    private static String text(Environment environment, String property, String fallback) {
        String value = blankToNull(environment.getProperty(property));
        return value == null ? fallback : value;
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip();
    }

    private record EmbeddingIdentity(String provider, String model, int dimension) {
    }
}
