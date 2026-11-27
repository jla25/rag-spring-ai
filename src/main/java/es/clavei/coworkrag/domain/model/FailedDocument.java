package es.clavei.coworkrag.domain.model;

/** Documento que no se pudo leer. Se conserva la versión anterior. */
public record FailedDocument(String path, String error) {
}
