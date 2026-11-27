package es.clavei.coworkrag.domain.error;

/** El proveedor o la base de datos siguen sin responder tras los reintentos. */
public class ProviderUnavailableException extends ProviderException {

    public ProviderUnavailableException(String message) {
        super(message);
    }

    public ProviderUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
