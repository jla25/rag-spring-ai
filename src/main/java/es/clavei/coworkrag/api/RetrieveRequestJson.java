package es.clavei.coworkrag.api;

/** Cuerpo de {@code POST /debug/retrieve}. */
public record RetrieveRequestJson(String question, Integer topK, String mode) {
}
