package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.error.EvalConflictException;
import es.clavei.coworkrag.domain.error.EvalNotFoundException;
import es.clavei.coworkrag.domain.model.EvalRunRecord;
import es.clavei.coworkrag.domain.port.ChunkRetriever;
import es.clavei.coworkrag.domain.port.EvalRunStore;
import es.clavei.coworkrag.domain.port.PrivacyGuard;
import es.clavei.coworkrag.evaluation.EvalCompare;
import es.clavei.coworkrag.evaluation.EvalDatasets;
import es.clavei.coworkrag.evaluation.EvalQuestion;
import es.clavei.coworkrag.evaluation.EvalRunner;
import es.clavei.coworkrag.evaluation.FaithfulnessJudge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.convert.DurationStyle;

/** Lanza y consulta ejecuciones. Como mucho una está en marcha. */
public final class EvalRunService {

    private static final Logger log = LoggerFactory.getLogger(EvalRunService.class);
    private static final Set<String> DATASETS = Set.of("main", "lexical", "conditions");

    private final EvalRunStore store;
    private final Path datasetsPath;
    private final RetrievalService retrieval;
    private final PrivacyGuard privacy;
    private final RagQueryService query;
    private final FaithfulnessJudge judge;
    private final EvalConfigPhoto photo;
    private final Executor executor;
    private final int defaultRepeats;
    private final Duration defaultDelay;
    private final String defaultPromptVersion;
    private final String defaultMode;
    private final int defaultTopK;
    private final Double defaultThreshold;
    private final Semaphore permits = new Semaphore(1);

    public EvalRunService(
            EvalRunStore store,
            Path datasetsPath,
            RetrievalService retrieval,
            PrivacyGuard privacy,
            RagQueryService query,
            FaithfulnessJudge judge,
            EvalConfigPhoto photo,
            Executor executor,
            int defaultRepeats,
            Duration defaultDelay,
            String defaultPromptVersion,
            String defaultMode,
            int defaultTopK,
            Double defaultThreshold) {
        this.store = store;
        this.datasetsPath = datasetsPath;
        this.retrieval = retrieval;
        this.privacy = privacy;
        this.query = query;
        this.judge = judge;
        this.photo = photo;
        this.executor = executor;
        this.defaultRepeats = defaultRepeats;
        this.defaultDelay = defaultDelay;
        this.defaultPromptVersion = defaultPromptVersion;
        this.defaultMode = defaultMode;
        this.defaultTopK = defaultTopK;
        this.defaultThreshold = defaultThreshold;
    }

    public List<EvalDataset> datasets() {
        List<EvalDataset> datasets = new ArrayList<>();
        for (String name : List.of("main", "lexical", "conditions", "offtopic")) {
            Path path = this.datasetsPath.resolve(name + ".json");
            if (!Files.isRegularFile(path)) {
                continue;
            }
            Map<String, Object> file = EvalDatasets.read(path);
            Object questions = file.get("questions");
            datasets.add(new EvalDataset(
                    name,
                    file.get("description") instanceof String description ? description : null,
                    questions instanceof List<?> list ? list : List.of()));
        }
        return List.copyOf(datasets);
    }

    public Started start(EvalLaunch launch) {
        String dataset = datasetName(launch.dataset());
        String label = label(launch.label());
        int repeats = repeats(launch.repeats());
        boolean judgeRequested = Boolean.TRUE.equals(launch.judge());
        Duration delay = delay(launch.delay());
        String promptVersion = promptVersion(launch.promptVersion());
        String mode = mode(launch.retrievalMode());
        int topK = topK(launch.topK());
        Double threshold = threshold(launch.similarityThreshold());
        List<EvalQuestion> questions = load(dataset);
        if (!this.permits.tryAcquire()) {
            throw new EvalConflictException("another evaluation is already running");
        }
        UUID id = UUID.randomUUID();
        try {
            if (this.store.hasActive()) {
                throw new EvalConflictException("another evaluation is already running");
            }
            Map<String, Object> config = this.photo.take(promptVersion, mode, topK, threshold, judgeRequested);
            this.store.insert(id, label, dataset, params(launch, repeats, judgeRequested, delay, promptVersion, mode, topK, threshold), config, questions.size());
        }
        catch (RuntimeException exception) {
            this.permits.release();
            throw exception;
        }
        double delaySeconds = delay.toNanos() / 1_000_000_000.0;
        try {
            this.executor.execute(() -> {
                try {
                    execute(id, questions, repeats, delaySeconds, judgeRequested, promptVersion, mode, topK, threshold, label);
                }
                finally {
                    this.permits.release();
                }
            });
        }
        catch (RuntimeException exception) {
            this.permits.release();
            this.store.markFailed(id, failure(exception));
            throw exception;
        }
        return new Started(id, "queued");
    }

    public List<EvalRunRecord> list(int limit) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("limit must be between 1 and 100");
        }
        return this.store.list(limit);
    }

    public EvalRunRecord get(UUID id) {
        return require(id);
    }

    public Map<String, Object> compare(UUID a, UUID b) {
        if (a == null || b == null) {
            throw new IllegalArgumentException("compare requires a and b");
        }
        EvalRunRecord left = require(a);
        EvalRunRecord right = require(b);
        if (!"done".equals(left.status()) || left.report() == null
                || !"done".equals(right.status()) || right.report() == null) {
            throw new EvalConflictException("evaluation run has not finished");
        }
        return EvalCompare.diff(left.report(), right.report());
    }

    public Map<String, Object> report(UUID id) {
        EvalRunRecord run = require(id);
        if (!"done".equals(run.status()) || run.report() == null) {
            throw new EvalConflictException("evaluation run has not finished");
        }
        return run.report();
    }

    public void recoverInterrupted() {
        this.store.markInterrupted();
    }

    private void execute(
            UUID id,
            List<EvalQuestion> questions,
            int repeats,
            double delaySeconds,
            boolean judgeRequested,
            String promptVersion,
            String mode,
            int topK,
            Double threshold,
            String label) {
        try {
            this.store.markRunning(id);
            ChunkRetriever retriever = this.retrieval.retriever(mode);
            FaithfulnessJudge activeJudge = judgeRequested ? this.judge : null;
            EvalRunner runner = new EvalRunner(
                    this.privacy,
                    retriever,
                    this.query,
                    topK,
                    activeJudge,
                    new RagRuntimeSettings(promptVersion, mode, topK, threshold));
            Map<String, Object> body = runner.run(
                    questions, repeats, delaySeconds, done -> this.store.updateProgress(id, done, questions.size()));
            Map<String, Object> config = map(this.store.find(id).orElseThrow().config());
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("label", label);
            report.put("config", config);
            report.putAll(body);
            @SuppressWarnings("unchecked")
            Map<String, Object> summary = (Map<String, Object>) body.get("summary");
            this.store.markDone(id, summary, report);
        }
        catch (RuntimeException exception) {
            log.warn("evaluation run {} failed", id, exception);
            this.store.markFailed(id, failure(exception));
        }
    }

    private List<EvalQuestion> load(String dataset) {
        Path path = this.datasetsPath.resolve(dataset + ".json");
        if (!DATASETS.contains(dataset) || !Files.isRegularFile(path)) {
            throw new EvalNotFoundException("evaluation dataset not found: " + dataset);
        }
        return EvalDatasets.loadQuestions(path);
    }

    private EvalRunRecord require(UUID id) {
        return this.store.find(id)
                .orElseThrow(() -> new EvalNotFoundException("evaluation run not found"));
    }

    private static String datasetName(String dataset) {
        if (dataset == null || dataset.isBlank()) {
            throw new IllegalArgumentException("dataset must not be blank");
        }
        return dataset.strip();
    }

    private static String label(String label) {
        if (label == null || label.isBlank()) {
            throw new IllegalArgumentException("label must not be blank");
        }
        String text = label.strip();
        if (text.length() > 120 || text.indexOf('/') >= 0 || text.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("label must be a short name without a path");
        }
        return text;
    }

    private int repeats(Integer repeats) {
        if (repeats == null) {
            return this.defaultRepeats;
        }
        if (repeats < 0) {
            throw new IllegalArgumentException("repeats must be >= 0");
        }
        return repeats;
    }

    private Duration delay(String raw) {
        if (raw == null || raw.isBlank()) {
            return this.defaultDelay;
        }
        Duration parsed;
        try {
            parsed = DurationStyle.detectAndParse(raw.strip());
        }
        catch (RuntimeException exception) {
            throw new IllegalArgumentException("delay is not a duration");
        }
        if (parsed.isNegative()) {
            throw new IllegalArgumentException("delay must not be negative");
        }
        return parsed;
    }

    private String promptVersion(String raw) {
        if (raw == null || raw.isBlank()) {
            return this.defaultPromptVersion;
        }
        String version = raw.strip();
        if (!version.matches("v\\d+")) {
            throw new IllegalArgumentException("prompt version must look like v1");
        }
        return version;
    }

    private String mode(String raw) {
        if (raw == null || raw.isBlank()) {
            return this.defaultMode;
        }
        String mode = raw.strip().toLowerCase(Locale.ROOT);
        if (!"vector".equals(mode) && !"hybrid".equals(mode)) {
            throw new IllegalArgumentException("mode must be vector or hybrid");
        }
        return mode;
    }

    private int topK(Integer raw) {
        if (raw == null) {
            return this.defaultTopK;
        }
        if (raw < 1) {
            throw new IllegalArgumentException("topK must be >= 1");
        }
        return raw;
    }

    private Double threshold(Double raw) {
        if (raw == null) {
            return this.defaultThreshold;
        }
        if (raw < 0 || raw > 1) {
            throw new IllegalArgumentException("similarity threshold must be between 0 and 1");
        }
        return raw;
    }

    private static Map<String, Object> params(
            EvalLaunch launch,
            int repeats,
            boolean judge,
            Duration delay,
            String promptVersion,
            String mode,
            int topK,
            Double threshold) {
        Map<String, Object> overrides = new LinkedHashMap<>();
        if (launch.promptVersion() != null && !launch.promptVersion().isBlank()) {
            overrides.put("prompt_version", promptVersion);
        }
        if (launch.retrievalMode() != null && !launch.retrievalMode().isBlank()) {
            overrides.put("retrieval_mode", mode);
        }
        if (launch.topK() != null) {
            overrides.put("top_k", topK);
        }
        if (launch.similarityThreshold() != null) {
            overrides.put("similarity_threshold", threshold);
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("repeats", repeats);
        params.put("judge", judge);
        params.put("delay_seconds", delay.toNanos() / 1_000_000_000.0);
        params.put("overrides", overrides);
        return params;
    }

    private static Map<String, Object> map(Map<String, Object> value) {
        return value == null ? Map.of() : value;
    }

    private static String failure(RuntimeException exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank()
                ? exception.getClass().getSimpleName()
                : exception.getClass().getSimpleName() + ": " + message;
    }

    public record Started(UUID runId, String status) {
    }
}
