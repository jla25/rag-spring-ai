package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.CalibrationService;
import es.clavei.coworkrag.application.EvalDataset;
import es.clavei.coworkrag.application.EvalLaunch;
import es.clavei.coworkrag.application.EvalRunService;
import es.clavei.coworkrag.domain.model.EvalRunRecord;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** Evaluación: conjuntos, ejecuciones y el informe descargable. */
@RestController
@RequestMapping("/api/v1")
public class EvalController {

    private final EvalRunService evalRunService;
    private final CalibrationService calibrationService;
    private final RagMetrics ragMetrics;

    public EvalController(
            EvalRunService evalRunService, CalibrationService calibrationService, RagMetrics ragMetrics) {
        this.evalRunService = evalRunService;
        this.calibrationService = calibrationService;
        this.ragMetrics = ragMetrics;
    }

    @GetMapping("/eval/datasets")
    public List<EvalDataset> datasets() {
        return this.evalRunService.datasets();
    }

    @PostMapping("/eval/runs")
    public ResponseEntity<AcceptedJson> start(@RequestBody EvalRunRequestJson request) {
        try {
            EvalRunService.Started started = this.evalRunService.start(toLaunch(request));
            this.ragMetrics.evalRun();
            URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                    .path("/{id}")
                    .buildAndExpand(started.runId())
                    .toUri();
            return ResponseEntity.accepted().location(location).body(new AcceptedJson(started.runId(), started.status()));
        }
        catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, exception.getMessage());
        }
    }

    @GetMapping("/eval/runs")
    public List<SummaryJson> list(@RequestParam(name = "limit", defaultValue = "20") int limit) {
        try {
            return this.evalRunService.list(limit).stream().map(SummaryJson::from).toList();
        }
        catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, exception.getMessage());
        }
    }

    @GetMapping("/eval/runs/compare")
    public Map<String, Object> compare(@RequestParam UUID a, @RequestParam UUID b) {
        try {
            return this.evalRunService.compare(a, b);
        }
        catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, exception.getMessage());
        }
    }

    @PostMapping("/eval/calibration")
    public Map<String, Object> calibrate(@RequestBody(required = false) CalibrationRequestJson request) {
        try {
            CalibrationRequestJson body = request == null
                    ? new CalibrationRequestJson(null, null)
                    : request;
            return this.calibrationService.calibrate(body.datasets(), body.offTopic());
        }
        catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, exception.getMessage());
        }
    }

    @GetMapping("/eval/runs/{id}")
    public RunJson get(@PathVariable UUID id) {
        return RunJson.from(this.evalRunService.get(id));
    }

    @GetMapping(value = "/eval/runs/{id}/report.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> report(@PathVariable UUID id) {
        Map<String, Object> report = this.evalRunService.report(id);
        String label = report.get("label") instanceof String text ? text : "report";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename(label) + "\"")
                .body(report);
    }

    private static EvalLaunch toLaunch(EvalRunRequestJson request) {
        if (request == null) {
            throw new IllegalArgumentException("request body is required");
        }
        EvalRunRequestJson.OverridesJson overrides = request.overrides();
        return new EvalLaunch(
                request.dataset(),
                request.label(),
                request.repeats(),
                request.judge(),
                request.delay(),
                overrides == null ? null : overrides.promptVersion(),
                overrides == null ? null : overrides.retrievalMode(),
                overrides == null ? null : overrides.topK(),
                overrides == null ? null : overrides.similarityThreshold());
    }

    private static String filename(String label) {
        String safe = label.replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.isBlank()) {
            safe = "report";
        }
        return safe + ".json";
    }

    public record AcceptedJson(UUID runId, String status) {
    }

    public record SummaryJson(
            UUID runId,
            String label,
            String dataset,
            String status,
            Map<String, Object> summary,
            OffsetDateTime createdAt,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt) {

        static SummaryJson from(EvalRunRecord run) {
            return new SummaryJson(
                    run.id(), run.label(), run.dataset(), run.status(), run.summary(),
                    run.createdAt(), run.startedAt(), run.finishedAt());
        }
    }

    public record RunJson(
            UUID runId,
            String label,
            String dataset,
            String status,
            Map<String, Object> params,
            Map<String, Object> progress,
            Map<String, Object> config,
            Map<String, Object> summary,
            Map<String, Object> report,
            String error,
            OffsetDateTime createdAt,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt) {

        static RunJson from(EvalRunRecord run) {
            return new RunJson(
                    run.id(),
                    run.label(),
                    run.dataset(),
                    run.status(),
                    run.params(),
                    run.progress(),
                    run.config(),
                    run.summary(),
                    run.report(),
                    run.error(),
                    run.createdAt(),
                    run.startedAt(),
                    run.finishedAt());
        }
    }
}
