package es.clavei.coworkrag.api;

import es.clavei.coworkrag.domain.error.EvalConflictException;
import es.clavei.coworkrag.domain.error.EvalNotFoundException;
import es.clavei.coworkrag.domain.error.InvalidLlmOutputException;
import es.clavei.coworkrag.domain.error.ProviderException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/** Errores de la API. {@code InvalidLlmOutputException} es 502. {@code ProviderException} es 503. Pregunta inválida es 422. */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(InvalidLlmOutputException.class)
    ProblemDetail invalidLlmOutput(InvalidLlmOutputException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, exception.getMessage());
    }

    @ExceptionHandler(ProviderException.class)
    ProblemDetail providerUnavailable(ProviderException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage());
    }

    @ExceptionHandler(EvalConflictException.class)
    ProblemDetail evalConflict(EvalConflictException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    @ExceptionHandler(EvalNotFoundException.class)
    ProblemDetail evalNotFound(EvalNotFoundException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail responseStatus(ResponseStatusException exception) {
        String detail = exception.getReason() == null ? exception.getMessage() : exception.getReason();
        return ProblemDetail.forStatusAndDetail(exception.getStatusCode(), detail);
    }
}
