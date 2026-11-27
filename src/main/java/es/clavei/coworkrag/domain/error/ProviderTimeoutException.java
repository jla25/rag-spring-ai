package es.clavei.coworkrag.domain.error;

/** El proveedor no respondió dentro del tiempo configurado. */
public class ProviderTimeoutException extends ProviderException {

    public ProviderTimeoutException(String message) {
        super(message);
    }

    public ProviderTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
