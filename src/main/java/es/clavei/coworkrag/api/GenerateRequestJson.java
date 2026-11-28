package es.clavei.coworkrag.api;

/** Cuerpo de {@code POST /debug/generate}. */
public record GenerateRequestJson(String question, String promptVersion) {
}
