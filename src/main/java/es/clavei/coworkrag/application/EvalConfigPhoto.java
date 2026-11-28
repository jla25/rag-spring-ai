package es.clavei.coworkrag.application;

import java.util.Map;

/** Foto de la configuración efectiva de una ejecución. La rellena {@code config}. */
@FunctionalInterface
public interface EvalConfigPhoto {

    Map<String, Object> take(
            String promptVersion,
            String retrievalMode,
            int topK,
            Double similarityThreshold,
            boolean judge);
}
