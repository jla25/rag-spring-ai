package es.clavei.coworkrag.domain.error;

/** Configuración incoherente o proveedor no disponible al arrancar. */
public class ConfigurationException extends RagException {

    public ConfigurationException(String message) {
        super(message);
    }

    public ConfigurationException(String message, Throwable cause) {
        super(message, cause);
    }
}
