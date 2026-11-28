package es.clavei.coworkrag.domain.model;

/** Documento en el registro, sin el contenido que se trocea. */
public record IndexedDocument(
        String docId,
        String path,
        String title,
        String sha256,
        DocumentMetadata metadata,
        DocumentStatus status) {
}
