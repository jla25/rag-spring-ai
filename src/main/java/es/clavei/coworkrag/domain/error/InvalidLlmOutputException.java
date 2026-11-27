package es.clavei.coworkrag.domain.error;

/** El modelo devolvió una salida que no cumple el esquema. */
public class InvalidLlmOutputException extends ProviderException {

    public InvalidLlmOutputException(String message) {
        super(message);
    }

    public InvalidLlmOutputException(String message, Throwable cause) {
        super(message, cause);
    }
}
