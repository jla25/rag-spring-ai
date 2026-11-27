package es.clavei.coworkrag.domain.error;

/** Raíz de los errores del dominio. */
public class RagException extends RuntimeException {

    public RagException(String message) {
        super(message);
    }

    public RagException(String message, Throwable cause) {
        super(message, cause);
    }
}
