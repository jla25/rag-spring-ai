package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.QueryTrace;
import es.clavei.coworkrag.application.RagQueryService;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Preguntas a la documentación interna. */
@RestController
@RequestMapping("/api/v1")
public class AskController {

    private final RagQueryService ragQueryService;
    private final RagMetrics ragMetrics;

    public AskController(RagQueryService ragQueryService, RagMetrics ragMetrics) {
        this.ragQueryService = ragQueryService;
        this.ragMetrics = ragMetrics;
    }

    @PostMapping("/ask")
    public AskResponseJson ask(@RequestBody AskRequestJson request) {
        try {
            String question = request == null ? "" : request.question();
            QueryTrace trace = this.ragQueryService.askTraced(question);
            this.ragMetrics.ask(trace.answer().found(), trace.gatePassed());
            return AskResponseJson.from(trace.answer());
        }
        catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, exception.getMessage());
        }
    }
}
