package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.RetrievalService;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Inspección de la recuperación. */
@RestController
@RequestMapping("/api/v1")
public class RetrieveController {

    private final RetrievalService retrievalService;

    public RetrieveController(RetrievalService retrievalService) {
        this.retrievalService = retrievalService;
    }

    @PostMapping("/debug/retrieve")
    public RetrieveResponseJson retrieve(@RequestBody RetrieveRequestJson request) {
        try {
            String question = request == null ? "" : request.question();
            Integer topK = request == null ? null : request.topK();
            String mode = request == null ? null : request.mode();
            return RetrieveResponseJson.from(retrievalService.retrieve(question, topK, mode));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, exception.getMessage());
        }
    }
}
