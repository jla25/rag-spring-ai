package es.clavei.coworkrag.domain.model;

/** Documento cargado y normalizado. */
public record Document(
        String docId,
        String path,
        String title,
        String content,
        String sha256,
        DocumentMetadata metadata,
        DocumentStatus status) {
}
