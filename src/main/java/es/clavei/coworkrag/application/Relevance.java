package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.List;

/** Umbral de relevancia: si el mejor coseno no llega, no se llama al LLM. */
public final class Relevance {

    private Relevance() {
    }

    public static Double bestSimilarity(List<RetrievedChunk> chunks) {
        Double best = null;
        for (RetrievedChunk chunk : chunks) {
            Double score = chunk.vectorScore();
            if (score == null) {
                continue;
            }
            if (best == null || score > best) {
                best = score;
            }
        }
        return best;
    }

    public static boolean passes(List<RetrievedChunk> chunks, double threshold) {
        Double best = bestSimilarity(chunks);
        return best != null && best >= threshold;
    }
}
