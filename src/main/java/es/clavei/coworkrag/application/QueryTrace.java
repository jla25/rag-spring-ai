package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.model.Answer;
import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.List;

/** Respuesta más los fragmentos con los que se construyó. */
public record QueryTrace(Answer answer, List<RetrievedChunk> retrieved) {

    public QueryTrace {
        retrieved = List.copyOf(retrieved);
    }
}
