package es.clavei.coworkrag.rag.advisor;

import es.clavei.coworkrag.domain.error.RagException;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import tools.jackson.databind.json.JsonMapper;

/** Una línea JSON por paso, con {@code request_id}, {@code step} y {@code duration_ms}. */
public final class AdvisorStepLog {

    private static final Logger log = LoggerFactory.getLogger("es.clavei.coworkrag.rag.query");
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private AdvisorStepLog() {
    }

    public static void info(String requestId, String step, Map<String, Object> fields, long startNanos) {
        withStep(step, () -> log.info("{}", json(line(requestId, step, fields, startNanos, null))));
    }

    public static RuntimeException error(
            String requestId, String step, Map<String, Object> fields, long startNanos, RuntimeException exception) {
        RuntimeException unwrapped = unwrap(exception);
        withStep(step, () -> log.error("{}", json(line(requestId, step, fields, startNanos, unwrapped))));
        return unwrapped;
    }

    private static void withStep(String step, Runnable logLine) {
        String previous = MDC.get("step");
        MDC.put("step", step);
        try {
            logLine.run();
        }
        finally {
            if (previous == null) {
                MDC.remove("step");
            }
            else {
                MDC.put("step", previous);
            }
        }
    }

    public static RuntimeException unwrap(RuntimeException exception) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof RagException rag) {
                return rag;
            }
            current = current.getCause();
        }
        return exception;
    }

    private static Map<String, Object> line(
            String requestId, String step, Map<String, Object> fields, long startNanos, RuntimeException error) {
        Map<String, Object> line = new LinkedHashMap<>(fields);
        line.put("request_id", requestId);
        line.put("step", step);
        if (error != null) {
            line.put("error", error.getClass().getSimpleName() + ": " + error.getMessage());
        }
        line.put("duration_ms", durationMs(startNanos));
        return line;
    }

    private static double durationMs(long startNanos) {
        double ms = (System.nanoTime() - startNanos) / 1_000_000.0;
        return Math.round(ms * 10.0) / 10.0;
    }

    private static String json(Map<String, Object> line) {
        return MAPPER.writeValueAsString(line);
    }
}
