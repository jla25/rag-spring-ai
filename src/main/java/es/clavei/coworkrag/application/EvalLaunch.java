package es.clavei.coworkrag.application;

/** Petición de ejecución. Un campo nulo significa «usa el valor de la configuración». */
public record EvalLaunch(
        String dataset,
        String label,
        Integer repeats,
        Boolean judge,
        String delay,
        String promptVersion,
        String retrievalMode,
        Integer topK,
        Double similarityThreshold) {
}
