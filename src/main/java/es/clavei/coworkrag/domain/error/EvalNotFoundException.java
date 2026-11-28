package es.clavei.coworkrag.domain.error;

/** El conjunto o la ejecución no existen. */
public class EvalNotFoundException extends RagException {

    public EvalNotFoundException(String message) {
        super(message);
    }
}
