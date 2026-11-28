package es.clavei.coworkrag.domain.error;

/** Hay otra ejecución en marcha, o se pide un informe que aún no está listo. */
public class EvalConflictException extends RagException {

    public EvalConflictException(String message) {
        super(message);
    }
}
