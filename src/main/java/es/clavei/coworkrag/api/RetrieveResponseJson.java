package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.RetrievalReport;
import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.List;
import java.util.Locale;

/** Informe de recuperación en JSON snake_case. */
public record RetrieveResponseJson(
        List<RetrievedChunkJson> chunks,
        Double bestSimilarity,
        Double threshold,
        boolean passed,
        List<String> redactions) {

    static RetrieveResponseJson from(RetrievalReport report) {
        return new RetrieveResponseJson(
                report.chunks().stream().map(RetrievedChunkJson::from).toList(),
                report.bestSimilarity(),
                report.threshold(),
                report.passed(),
                report.redactions());
    }

    public record RetrievedChunkJson(
            String chunkId,
            String docId,
            String docTitle,
            String sectionPath,
            Integer page,
            String text,
            String docStatus,
            Double vectorScore,
            Integer textRank,
            double fusedScore) {

        static RetrievedChunkJson from(RetrievedChunk result) {
            return new RetrievedChunkJson(
                    result.chunk().chunkId(),
                    result.chunk().docId(),
                    result.docTitle(),
                    result.chunk().sectionPath(),
                    result.chunk().page(),
                    result.chunk().text(),
                    result.docStatus().name().toLowerCase(Locale.ROOT),
                    result.vectorScore(),
                    result.textRank(),
                    result.fusedScore());
        }
    }
}
