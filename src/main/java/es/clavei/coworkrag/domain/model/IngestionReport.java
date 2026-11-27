package es.clavei.coworkrag.domain.model;

import java.util.List;

/**
 * Resumen de una ingesta. {@code created} es el contador que en la API se llama {@code new}.
 * {@code embeddingsWritten} lo rellena la ingesta cuando exista el perfil de embeddings.
 */
public record IngestionReport(
        int created,
        int updated,
        int unchanged,
        int deleted,
        List<FailedDocument> failed,
        int chunksWritten,
        int embeddingsWritten,
        int durationMs) {

    public IngestionReport {
        failed = List.copyOf(failed);
    }
}
