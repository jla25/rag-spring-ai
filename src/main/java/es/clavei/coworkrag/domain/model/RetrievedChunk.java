package es.clavei.coworkrag.domain.model;

/** Fragmento recuperado, con las puntuaciones de la búsqueda. */
public record RetrievedChunk(
        Chunk chunk,
        String docTitle,
        DocumentStatus docStatus,
        Double vectorScore,
        Integer textRank,
        double fusedScore) {
}
