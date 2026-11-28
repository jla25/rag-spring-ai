package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.List;

/** Resultado de {@code POST /debug/retrieve}: fragmentos y decisión del umbral. */
public record RetrievalReport(
        List<RetrievedChunk> chunks,
        Double bestSimilarity,
        Double threshold,
        boolean passed,
        List<String> redactions) {

    public RetrievalReport {
        chunks = List.copyOf(chunks);
        redactions = List.copyOf(redactions);
    }
}
