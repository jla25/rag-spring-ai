package es.clavei.coworkrag.api;

import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.stereotype.Component;

/** Contadores Prometheus de ask, ingesta y evaluaciones. */
@Component
public final class RagMetrics {

    private final MeterRegistry registry;

    public RagMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void ask(boolean found, boolean gatePassed) {
        this.registry.counter(
                        "rag.ask",
                        "found", Boolean.toString(found),
                        "gate", gatePassed ? "passed" : "blocked")
                .increment();
    }

    public void ingestDocuments(int count) {
        this.registry.counter("rag.ingest.documents").increment(Math.max(0, count));
    }

    public void evalRun() {
        this.registry.counter("rag.eval.runs").increment();
    }
}
