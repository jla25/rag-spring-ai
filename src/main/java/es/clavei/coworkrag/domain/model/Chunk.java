package es.clavei.coworkrag.domain.model;

/** Fragmento de un documento. El índice no puede ser negativo. */
public record Chunk(
        String chunkId,
        String docId,
        int chunkIndex,
        String sectionPath,
        Integer page,
        String text) {

    public Chunk {
        if (chunkIndex < 0) {
            throw new IllegalArgumentException("chunkIndex must be >= 0");
        }
    }
}
