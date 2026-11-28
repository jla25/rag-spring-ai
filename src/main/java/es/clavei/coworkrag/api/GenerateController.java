package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.RagQueryService;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Inspección de la generación: siempre llama al modelo. */
@RestController
@RequestMapping("/api/v1")
public class GenerateController {

    private final RagQueryService ragQueryService;

    public GenerateController(RagQueryService ragQueryService) {
        this.ragQueryService = ragQueryService;
    }

    @PostMapping("/debug/generate")
    public GenerateResponseJson generate(@RequestBody GenerateRequestJson request) {
        try {
            String question = request == null ? "" : request.question();
            String promptVersion = request == null ? null : request.promptVersion();
            return GenerateResponseJson.from(this.ragQueryService.generate(question, promptVersion));
        }
        catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, exception.getMessage());
        }
    }
}
