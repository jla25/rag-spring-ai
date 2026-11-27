package es.clavei.coworkrag.domain.error;

/** El proveedor de chat o de embeddings falló. */
public class ProviderException extends RagException {

    public ProviderException(String message) {
        super(message);
    }

    public ProviderException(String message, Throwable cause) {
        super(message, cause);
    }
}
