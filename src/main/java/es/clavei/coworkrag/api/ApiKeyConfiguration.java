package es.clavei.coworkrag.api;

import es.clavei.coworkrag.config.RagProperties;

import java.util.List;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/** Registra {@link ApiKeyFilter} solo en {@code /api/*}, después de {@link RequestIdFilter}. */
@Configuration
public class ApiKeyConfiguration {

    @Bean
    FilterRegistrationBean<ApiKeyFilter> apiKeyFilter(RagProperties properties) {
        String key = properties.api().key();
        FilterRegistrationBean<ApiKeyFilter> registration = new FilterRegistrationBean<>(new ApiKeyFilter(key));
        registration.setName("apiKeyFilter");
        registration.setUrlPatterns(List.of("/api/*"));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }
}
