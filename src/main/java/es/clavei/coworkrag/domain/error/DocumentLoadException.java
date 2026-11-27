package es.clavei.coworkrag.domain.error;

/** Un documento no se pudo leer o interpretar. */
public class DocumentLoadException extends RagException {

    public DocumentLoadException(String message) {
        super(message);
    }

    public DocumentLoadException(String message, Throwable cause) {
        super(message, cause);
    }
}
