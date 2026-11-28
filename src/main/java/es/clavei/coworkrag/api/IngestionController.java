package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.IngestionService;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.IndexedDocument;
import es.clavei.coworkrag.domain.model.IngestionReport;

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
    private final RagMetrics ragMetrics;

    public IngestionController(IngestionService ingestionService, RagMetrics ragMetrics) {
        this.ingestionService = ingestionService;
        this.ragMetrics = ragMetrics;
    }

    @PostMapping("/ingest")
    public IngestionReportJson ingest(@RequestParam(defaultValue = "false") boolean force) {
        IngestionReport report = ingestionService.run(force);
        this.ragMetrics.ingestDocuments(report.created() + report.updated() + report.unchanged());
        return IngestionReportJson.from(report);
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
