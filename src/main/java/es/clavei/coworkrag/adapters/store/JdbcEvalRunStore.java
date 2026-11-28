package es.clavei.coworkrag.adapters.store;

import es.clavei.coworkrag.domain.error.EvalConflictException;
import es.clavei.coworkrag.domain.model.EvalRunRecord;
import es.clavei.coworkrag.domain.port.EvalRunStore;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** {@link EvalRunStore} sobre {@code eval_runs}. */
public final class JdbcEvalRunStore implements EvalRunStore {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final JdbcClient jdbc;

    public JdbcEvalRunStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean hasActive() {
        return Boolean.TRUE.equals(this.jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM eval_runs WHERE status IN ('queued', 'running')
                )
                """).query(Boolean.class).single());
    }

    @Override
    public void insert(
            UUID id,
            String label,
            String dataset,
            Map<String, Object> params,
            Map<String, Object> config,
            int totalQuestions) {
        try {
            this.jdbc.sql("""
                    INSERT INTO eval_runs (run_id, label, dataset, status, params, config, progress)
                    VALUES (:id, :label, :dataset, 'queued',
                            CAST(:params AS jsonb), CAST(:config AS jsonb), CAST(:progress AS jsonb))
                    """)
                    .param("id", id)
                    .param("label", label)
                    .param("dataset", dataset)
                    .param("params", json(params))
                    .param("config", json(config))
                    .param("progress", json(progress(0, totalQuestions)))
                    .update();
        }
        catch (DataIntegrityViolationException exception) {
            if (isActiveConflict(exception)) {
                throw new EvalConflictException("another evaluation is already running");
            }
            throw exception;
        }
    }

    @Override
    public void markRunning(UUID id) {
        this.jdbc.sql("""
                UPDATE eval_runs
                SET status = 'running', started_at = now()
                WHERE run_id = :id
                """)
                .param("id", id)
                .update();
    }

    @Override
    public void updateProgress(UUID id, int done, int total) {
        this.jdbc.sql("""
                UPDATE eval_runs
                SET progress = CAST(:progress AS jsonb)
                WHERE run_id = :id
                """)
                .param("progress", json(progress(done, total)))
                .param("id", id)
                .update();
    }

    @Override
    public void markDone(UUID id, Map<String, Object> summary, Map<String, Object> report) {
        this.jdbc.sql("""
                UPDATE eval_runs
                SET status = 'done',
                    summary = CAST(:summary AS jsonb),
                    report = CAST(:report AS jsonb),
                    finished_at = now()
                WHERE run_id = :id
                """)
                .param("summary", json(summary))
                .param("report", json(report))
                .param("id", id)
                .update();
    }

    @Override
    public void markFailed(UUID id, String error) {
        this.jdbc.sql("""
                UPDATE eval_runs
                SET status = 'failed', error = :error, finished_at = now()
                WHERE run_id = :id AND status IN ('queued', 'running')
                """)
                .param("error", error)
                .param("id", id)
                .update();
    }

    @Override
    public void markInterrupted() {
        this.jdbc.sql("""
                UPDATE eval_runs
                SET status = 'failed', error = 'interrumpida por reinicio', finished_at = now()
                WHERE status IN ('queued', 'running')
                """)
                .update();
    }

    @Override
    public Optional<EvalRunRecord> find(UUID id) {
        List<EvalRunRecord> rows = this.jdbc.sql("""
                SELECT run_id, label, dataset, status,
                       params::text AS params, config::text AS config, progress::text AS progress,
                       summary::text AS summary, report::text AS report, error,
                       created_at, started_at, finished_at
                FROM eval_runs
                WHERE run_id = :id
                """)
                .param("id", id)
                .query(JdbcEvalRunStore::fullRow)
                .list();
        return rows.stream().findFirst();
    }

    @Override
    public List<EvalRunRecord> list(int limit) {
        return this.jdbc.sql("""
                SELECT run_id, label, dataset, status, summary::text AS summary,
                       created_at, started_at, finished_at
                FROM eval_runs
                ORDER BY created_at DESC
                LIMIT :limit
                """)
                .param("limit", limit)
                .query(JdbcEvalRunStore::summaryRow)
                .list();
    }

    private static EvalRunRecord fullRow(ResultSet rs, int rowNum) throws SQLException {
        return new EvalRunRecord(
                rs.getObject("run_id", UUID.class),
                rs.getString("label"),
                rs.getString("dataset"),
                rs.getString("status"),
                map(rs.getString("params")),
                map(rs.getString("config")),
                map(rs.getString("progress")),
                map(rs.getString("summary")),
                map(rs.getString("report")),
                rs.getString("error"),
                time(rs, "created_at"),
                time(rs, "started_at"),
                time(rs, "finished_at"));
    }

    private static EvalRunRecord summaryRow(ResultSet rs, int rowNum) throws SQLException {
        return new EvalRunRecord(
                rs.getObject("run_id", UUID.class),
                rs.getString("label"),
                rs.getString("dataset"),
                rs.getString("status"),
                null,
                null,
                null,
                map(rs.getString("summary")),
                null,
                null,
                time(rs, "created_at"),
                time(rs, "started_at"),
                time(rs, "finished_at"));
    }

    private static Map<String, Object> progress(int done, int total) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("done", done);
        map.put("total", total);
        return map;
    }

    private static String json(Map<String, Object> value) {
        return JSON.writeValueAsString(value);
    }

    private static Map<String, Object> map(String json) {
        if (json == null) {
            return null;
        }
        return JSON.readValue(json, MAP);
    }

    private static OffsetDateTime time(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class);
    }

    private static boolean isActiveConflict(Throwable exception) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                return true;
            }
            String message = current.getMessage();
            if (message != null && message.contains("eval_runs_one_active")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
