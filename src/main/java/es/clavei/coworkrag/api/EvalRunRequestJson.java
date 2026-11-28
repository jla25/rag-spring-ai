package es.clavei.coworkrag.api;

/** Cuerpo de {@code POST /eval/runs}. Los campos nulos usan la configuración. */
public record EvalRunRequestJson(
        String dataset,
        String label,
        Integer repeats,
        Boolean judge,
        String delay,
        OverridesJson overrides) {

    public record OverridesJson(
            String promptVersion,
            String retrievalMode,
            Integer topK,
            Double similarityThreshold) {
    }
}
