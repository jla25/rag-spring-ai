package es.clavei.coworkrag.api;

import es.clavei.coworkrag.domain.model.FailedDocument;
import es.clavei.coworkrag.domain.model.IngestionReport;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Informe de ingesta en JSON: {@code created} del dominio se llama {@code new}. */
public record IngestionReportJson(
        @JsonProperty("new") int created,
        int updated,
        int unchanged,
        int deleted,
        List<FailedDocument> failed,
        int chunksWritten,
        int embeddingsWritten,
        int durationMs) {

    static IngestionReportJson from(IngestionReport report) {
        return new IngestionReportJson(
                report.created(),
                report.updated(),
                report.unchanged(),
                report.deleted(),
                report.failed(),
                report.chunksWritten(),
                report.embeddingsWritten(),
                report.durationMs());
    }
}
