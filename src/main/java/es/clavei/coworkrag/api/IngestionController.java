package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.IngestionService;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.IndexedDocument;

import java.util.List;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Ingesta y listado del registro. */
@RestController
@RequestMapping("/api/v1")
public class IngestionController {

    private final IngestionService ingestionService;

    public IngestionController(IngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @PostMapping("/ingest")
    public IngestionReportJson ingest(@RequestParam(defaultValue = "false") boolean force) {
        return IngestionReportJson.from(ingestionService.run(force));
    }

    @GetMapping("/documents")
    public List<IndexedDocument> documents(@RequestParam(required = false) String status) {
        DocumentStatus filter = null;
        if (status != null && !status.isBlank()) {
            try {
                filter = DocumentStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "status must be current or obsolete");
            }
        }
        return ingestionService.listDocuments(filter);
    }
}
