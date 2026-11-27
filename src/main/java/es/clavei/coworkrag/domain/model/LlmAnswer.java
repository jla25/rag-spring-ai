package es.clavei.coworkrag.domain.model;

import java.util.List;

/** Salida estructurada que se espera del modelo de respuesta. */
public record LlmAnswer(boolean found, String answer, List<String> citedChunkIds) {

    public LlmAnswer {
        citedChunkIds = List.copyOf(citedChunkIds);
    }
}
