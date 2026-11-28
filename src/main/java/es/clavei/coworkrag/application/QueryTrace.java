package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.model.Answer;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.model.Source;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Respuesta más los fragmentos con los que se construyó. */
public record QueryTrace(Answer answer, List<RetrievedChunk> retrieved, boolean gatePassed) {

    public QueryTrace {
        retrieved = List.copyOf(retrieved);
    }

    /** Fragmentos recuperados que la respuesta cita, en el orden de la cita. */
    public List<RetrievedChunk> citedChunks() {
        Map<String, RetrievedChunk> byId = new LinkedHashMap<>();
        for (RetrievedChunk chunk : this.retrieved) {
            byId.put(chunk.chunk().chunkId(), chunk);
        }
        List<RetrievedChunk> cited = new ArrayList<>();
        for (Source source : this.answer.sources()) {
            RetrievedChunk chunk = byId.get(source.chunkId());
            if (chunk == null) {
                throw new IllegalStateException("cited chunk was not retrieved: " + source.chunkId());
            }
            cited.add(chunk);
        }
        return List.copyOf(cited);
    }
}
