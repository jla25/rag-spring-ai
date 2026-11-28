package es.clavei.coworkrag.api;

import es.clavei.coworkrag.domain.error.ProviderException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/** Errores de la API. {@code ProviderException} es 503. Pregunta inválida es 422. */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(ProviderException.class)
    ProblemDetail providerUnavailable(ProviderException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage());
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail responseStatus(ResponseStatusException exception) {
        String detail = exception.getReason() == null ? exception.getMessage() : exception.getReason();
        return ProblemDetail.forStatusAndDetail(exception.getStatusCode(), detail);
    }
}
