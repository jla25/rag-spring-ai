package es.clavei.coworkrag.domain.model;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/** Fila de {@code eval_runs}. Los mapas JSON pueden ser nulos si aún no existen. */
public record EvalRunRecord(
        UUID id,
        String label,
        String dataset,
        String status,
        Map<String, Object> params,
        Map<String, Object> config,
        Map<String, Object> progress,
        Map<String, Object> summary,
        Map<String, Object> report,
        String error,
        OffsetDateTime createdAt,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt) {
}
