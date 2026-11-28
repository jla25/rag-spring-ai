package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.GenerateReport;
import es.clavei.coworkrag.application.RetrievalReport;
import es.clavei.coworkrag.domain.model.LlmAnswer;

import java.util.List;

/** Informe de {@code POST /debug/generate}. */
public record GenerateResponseJson(
        List<RetrieveResponseJson.RetrievedChunkJson> chunks,
        Double bestSimilarity,
        Double threshold,
        boolean passed,
        List<String> redactions,
        LlmJson llm) {

    static GenerateResponseJson from(GenerateReport report) {
        RetrieveResponseJson retrieve = RetrieveResponseJson.from(new RetrievalReport(
                report.chunks(),
                report.bestSimilarity(),
                report.threshold(),
                report.passed(),
                report.redactions()));
        return new GenerateResponseJson(
                retrieve.chunks(),
                retrieve.bestSimilarity(),
                retrieve.threshold(),
                retrieve.passed(),
                retrieve.redactions(),
                LlmJson.from(report.llmAnswer(), report.discardedCitations()));
    }

    public record LlmJson(boolean found, String answer, List<String> citedChunkIds, List<String> discardedCitations) {

        static LlmJson from(LlmAnswer answer, List<String> discarded) {
            return new LlmJson(answer.found(), answer.answer(), answer.citedChunkIds(), discarded);
        }
    }
}
