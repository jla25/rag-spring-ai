package es.clavei.coworkrag.domain.port;

import java.util.List;

/** Embeddings de fragmentos (documento) y de la pregunta. */
public interface DocumentEmbedder {

    List<float[]> embedDocuments(List<String> texts);

    float[] embedQuery(String text);
}
