package es.clavei.coworkrag.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Corre cuando el YAML del perfil ya está cargado y antes de Flyway.
 * Un fallo aquí aborta el arranque sin abrir la base ni pedir una clave.
 *
 * Spring Boot 4.1.2 deja el fichero {@code .imports} en la raíz del jar ejecutable,
 * fuera de {@code BOOT-INF/classes}, y el lanzador no lo carga. {@code main} registra
 * esta clase como listener, que sí corre.
 */
public class RagEnvironmentCheck
        implements EnvironmentPostProcessor, ApplicationListener<ApplicationEnvironmentPreparedEvent>, Ordered {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        RagConfigurationCheck.verify(environment);
    }

    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        RagConfigurationCheck.verify(event.getEnvironment());
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
