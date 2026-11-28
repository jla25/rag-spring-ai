package es.clavei.coworkrag.domain.port;

import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.List;

/** Recupera fragmentos con puntuaciones. Los adaptadores también implementan {@code DocumentRetriever}. */
public interface ChunkRetriever {

    List<RetrievedChunk> retrieve(String question, int topK);
}
