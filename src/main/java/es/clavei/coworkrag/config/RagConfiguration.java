package es.clavei.coworkrag.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registra {@link RagProperties}. */
@Configuration
@EnableConfigurationProperties(RagProperties.class)
public class RagConfiguration {
}
