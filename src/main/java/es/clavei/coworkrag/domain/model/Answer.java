package es.clavei.coworkrag.domain.model;

import java.util.List;

/** Respuesta final de una consulta. */
public record Answer(
        String requestId,
        boolean found,
        String answer,
        List<Source> sources,
        List<String> redactions) {

    public Answer {
        sources = List.copyOf(sources);
        redactions = List.copyOf(redactions);
    }
}
