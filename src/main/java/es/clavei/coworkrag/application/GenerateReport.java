package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.model.LlmAnswer;
import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.List;

/** Informe de {@code POST /debug/generate}: recuperación más la salida cruda del modelo. */
public record GenerateReport(
        List<RetrievedChunk> chunks,
        Double bestSimilarity,
        Double threshold,
        boolean passed,
        List<String> redactions,
        LlmAnswer llmAnswer,
        List<String> discardedCitations) {

    public GenerateReport {
        chunks = List.copyOf(chunks);
        redactions = List.copyOf(redactions);
        discardedCitations = List.copyOf(discardedCitations);
    }
}
