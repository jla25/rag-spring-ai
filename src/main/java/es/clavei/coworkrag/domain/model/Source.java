package es.clavei.coworkrag.domain.model;

/** Fuente citada que ve quien pregunta. */
public record Source(
        String docId,
        String title,
        String section,
        Integer page,
        String chunkId,
        String snippet,
        DocumentStatus status) {
}
