package es.clavei.coworkrag.application;

import java.util.Locale;

/** Configuración efectiva de una consulta. No se muta la configuración global. */
public record RagRuntimeSettings(String promptVersion, String mode, int topK, Double similarityThreshold) {

    public RagRuntimeSettings {
        mode = mode == null || mode.isBlank() ? "vector" : mode.strip().toLowerCase(Locale.ROOT);
    }

    public RagRuntimeSettings withPromptVersion(String version) {
        return new RagRuntimeSettings(version, mode, topK, similarityThreshold);
    }
}
