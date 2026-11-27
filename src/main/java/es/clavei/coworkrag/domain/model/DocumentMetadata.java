package es.clavei.coworkrag.domain.model;

import java.time.LocalDate;

/** Metadatos de la cabecera. No forman parte del contenido que se trocea. */
public record DocumentMetadata(
        String code,
        String version,
        LocalDate validFrom,
        LocalDate validTo,
        String replaces,
        String owner,
        LocalDate updatedOn,
        boolean superseded) {
}
