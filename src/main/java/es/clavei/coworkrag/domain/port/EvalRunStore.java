package es.clavei.coworkrag.domain.port;

import es.clavei.coworkrag.domain.model.EvalRunRecord;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Persistencia de las ejecuciones de evaluación. */
public interface EvalRunStore {

    boolean hasActive();

    void insert(
            UUID id,
            String label,
            String dataset,
            Map<String, Object> params,
            Map<String, Object> config,
            int totalQuestions);

    void markRunning(UUID id);

    void updateProgress(UUID id, int done, int total);

    void markDone(UUID id, Map<String, Object> summary, Map<String, Object> report);

    void markFailed(UUID id, String error);

    /** Pasa a failed las filas queued o running. Lo llama el arranque. */
    void markInterrupted();

    Optional<EvalRunRecord> find(UUID id);

    List<EvalRunRecord> list(int limit);
}
