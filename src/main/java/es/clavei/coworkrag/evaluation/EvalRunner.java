package es.clavei.coworkrag.evaluation;

import es.clavei.coworkrag.application.QueryTrace;
import es.clavei.coworkrag.application.RagQueryService;
import es.clavei.coworkrag.application.RagRuntimeSettings;
import es.clavei.coworkrag.domain.error.RagException;
import es.clavei.coworkrag.domain.model.Answer;
import es.clavei.coworkrag.domain.model.FaithfulnessVerdict;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.ChunkRetriever;
import es.clavei.coworkrag.domain.port.PrivacyGuard;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntConsumer;

/**
 * Evalúa un sistema ya configurado contra un conjunto. La recuperación se mide una vez;
 * el flujo completo se repite {@code repeats} veces.
 */
public final class EvalRunner {

    private final PrivacyGuard privacy;
    private final ChunkRetriever retriever;
    private final RagQueryService query;
    private final int topK;
    private final DoubleConsumer sleep;
    private final DoubleSupplier clock;
    private final FaithfulnessJudge judge;
    private final RagRuntimeSettings settings;

    public EvalRunner(PrivacyGuard privacy, ChunkRetriever retriever, RagQueryService query, int topK) {
        this(privacy, retriever, query, topK, EvalRunner::sleepSeconds, EvalRunner::nowSeconds, null, null);
    }

    public EvalRunner(
            PrivacyGuard privacy,
            ChunkRetriever retriever,
            RagQueryService query,
            int topK,
            FaithfulnessJudge judge) {
        this(privacy, retriever, query, topK, EvalRunner::sleepSeconds, EvalRunner::nowSeconds, judge, null);
    }

    public EvalRunner(
            PrivacyGuard privacy,
            ChunkRetriever retriever,
            RagQueryService query,
            int topK,
            FaithfulnessJudge judge,
            RagRuntimeSettings settings) {
        this(privacy, retriever, query, topK, EvalRunner::sleepSeconds, EvalRunner::nowSeconds, judge, settings);
    }

    public EvalRunner(
            PrivacyGuard privacy,
            ChunkRetriever retriever,
            RagQueryService query,
            int topK,
            DoubleConsumer sleep,
            DoubleSupplier clock) {
        this(privacy, retriever, query, topK, sleep, clock, null, null);
    }

    public EvalRunner(
            PrivacyGuard privacy,
            ChunkRetriever retriever,
            RagQueryService query,
            int topK,
            DoubleConsumer sleep,
            DoubleSupplier clock,
            FaithfulnessJudge judge) {
        this(privacy, retriever, query, topK, sleep, clock, judge, null);
    }

    public EvalRunner(
            PrivacyGuard privacy,
            ChunkRetriever retriever,
            RagQueryService query,
            int topK,
            DoubleConsumer sleep,
            DoubleSupplier clock,
            FaithfulnessJudge judge,
            RagRuntimeSettings settings) {
        this.privacy = privacy;
        this.retriever = retriever;
        this.query = query;
        this.topK = topK;
        this.sleep = sleep;
        this.clock = clock;
        this.judge = judge;
        this.settings = settings;
    }

    public Map<String, Object> run(List<EvalQuestion> questions, int repeats) {
        return run(questions, repeats, 0.0);
    }

    public Map<String, Object> run(List<EvalQuestion> questions, int repeats, double delaySeconds) {
        return run(questions, repeats, delaySeconds, null);
    }

    public Map<String, Object> run(
            List<EvalQuestion> questions, int repeats, double delaySeconds, IntConsumer afterQuestion) {
        List<Map<String, Object>> results = new ArrayList<>();
        for (EvalQuestion question : questions) {
            double start = this.clock.getAsDouble();
            List<RetrievedChunk> retrieved =
                    this.retriever.retrieve(this.privacy.redact(question.question()).text(), this.topK);
            double retrievalMs = round((this.clock.getAsDouble() - start) * 1000.0, 1);
            List<String> retrievedDocs = retrieved.stream().map(chunk -> chunk.chunk().docId()).toList();
            List<Map<String, Object>> runs = new ArrayList<>();
            for (int i = 0; i < repeats; i++) {
                runs.add(runOnce(question));
                if (delaySeconds != 0.0) {
                    this.sleep.accept(delaySeconds);
                }
            }
            List<Boolean> passed = runs.stream().map(run -> (Boolean) run.get("passed")).toList();
            double passRate = passed.isEmpty()
                    ? 0.0
                    : round(passed.stream().filter(value -> value).count() / (double) passed.size(), 3);
            Map<String, Object> retrieval = new LinkedHashMap<>();
            retrieval.put("retrieved_docs", retrievedDocs);
            retrieval.put("first_hit_rank", question.expectedDocs().isEmpty()
                    ? null
                    : Metrics.firstHitRank(retrievedDocs, question.expectedDocs()));
            retrieval.put("duration_ms", retrievalMs);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("id", question.id());
            result.put("category", question.category());
            result.put("question", question.question());
            result.put("expected_docs", question.expectedDocs());
            result.put("expected_found", question.expectedFound());
            result.put("current_version", question.currentVersion());
            result.put("expected_redactions", question.expectedRedactions());
            result.put("retrieval", retrieval);
            result.put("runs", runs);
            result.put("pass_rate", passRate);
            result.put("stable", Set.copyOf(passed).size() <= 1);
            results.add(result);
            if (afterQuestion != null) {
                afterQuestion.accept(results.size());
            }
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("created_at", OffsetDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.SECONDS)
                .toString()
                .replace("Z", "+00:00"));
        report.put("repeats", repeats);
        report.put("top_k", this.topK);
        report.put("summary", summarize(results));
        report.put("questions", results);
        return report;
    }

    private Map<String, Object> runOnce(EvalQuestion question) {
        QueryTrace trace;
        try {
            trace = this.settings == null
                    ? this.query.askTraced(question.question())
                    : this.query.askTraced(question.question(), this.settings);
        }
        catch (RagException exception) {
            Map<String, Object> run = new LinkedHashMap<>();
            run.put("error", exception.getClass().getSimpleName() + ": " + exception.getMessage());
            run.put("passed", false);
            return run;
        }
        Answer answer = trace.answer();
        Map<String, Boolean> checks = Metrics.checkAnswer(question, answer);
        Map<String, Object> run = new LinkedHashMap<>();
        run.put("found", answer.found());
        run.put("answer", answer.answer());
        run.put("source_docs", answer.sources().stream().map(source -> source.docId()).toList());
        run.put("redactions", answer.redactions());
        run.put("checks", checks);
        run.put("passed", checks.values().stream().allMatch(Boolean::booleanValue));
        if (this.judge != null && answer.found()) {
            try {
                FaithfulnessVerdict verdict = this.judge.judge(answer.answer(), trace.citedChunks());
                run.put("faithfulness", verdictMap(verdict));
            }
            catch (RagException exception) {
                Map<String, Object> error = new LinkedHashMap<>();
                error.put("error", exception.getClass().getSimpleName() + ": " + exception.getMessage());
                run.put("faithfulness", error);
            }
        }
        return run;
    }

    private static Map<String, Object> verdictMap(FaithfulnessVerdict verdict) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("score", verdict.score());
        map.put("claims_total", verdict.claimsTotal());
        map.put("unsupported_claims", verdict.unsupportedClaims());
        return map;
    }

    public static Map<String, Object> summarize(List<Map<String, Object>> results) {
        List<Map<String, Object>> withDocs = results.stream()
                .filter(result -> !list(result.get("expected_docs")).isEmpty())
                .toList();
        List<Integer> ranks = withDocs.stream()
                .map(result -> (Integer) map(result.get("retrieval")).get("first_hit_rank"))
                .toList();
        List<RunPair> runs = new ArrayList<>();
        for (Map<String, Object> result : results) {
            for (Object raw : list(result.get("runs"))) {
                runs.add(new RunPair(result, map(raw)));
            }
        }
        List<RunPair> ok = runs.stream().filter(pair -> !pair.run.containsKey("error")).toList();

        Map<String, Object> retrieval = new LinkedHashMap<>();
        retrieval.put("hit_rate_at_k", ratio(
                (int) ranks.stream().filter(Objects::nonNull).count(),
                ranks.size()));
        Double mrr = ranks.isEmpty()
                ? null
                : round(ranks.stream()
                        .filter(rank -> rank != null && rank != 0)
                        .mapToDouble(rank -> 1.0 / rank)
                        .sum() / ranks.size(), 3);
        retrieval.put("mrr", mrr);
        Double meanMs = results.isEmpty()
                ? null
                : round(results.stream()
                        .mapToDouble(result -> ((Number) map(result.get("retrieval")).get("duration_ms")).doubleValue())
                        .sum() / results.size(), 1);
        retrieval.put("mean_ms", meanMs);

        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("runs_passed", count(runs, (result, run) -> true));
        answers.put("found_correct", ratio(
                (int) ok.stream().filter(pair -> bool(map(pair.run.get("checks")).get("found"))).count(),
                runs.size()));
        answers.put("content_correct", ratio(
                (int) ok.stream()
                        .filter(pair -> bool(pair.result.get("expected_found")))
                        .filter(pair -> bool(map(pair.run.get("checks")).get("content")))
                        .count(),
                (int) runs.stream().filter(pair -> bool(pair.result.get("expected_found"))).count()));
        answers.put("abstention", count(runs, (result, run) -> !bool(result.get("expected_found"))));
        answers.put("current_version", count(runs, (result, run) -> bool(result.get("current_version"))));
        answers.put("privacy", count(runs, (result, run) -> !list(result.get("expected_redactions")).isEmpty()));

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("retrieval", retrieval);
        summary.put("answers", answers);
        summary.put("faithfulness", faithfulness(results));
        summary.put("unstable_questions", results.stream()
                .filter(result -> !bool(result.get("stable")))
                .map(result -> result.get("id"))
                .toList());
        summary.put("errors", runs.size() - ok.size());
        return summary;
    }

    public static String formatSummary(Map<String, Object> report) {
        Map<String, Object> summary = map(report.get("summary"));
        Map<String, Object> retrieval = map(summary.get("retrieval"));
        Map<String, Object> answers = map(summary.get("answers"));
        List<String> lines = new ArrayList<>();
        lines.add("Recuperación (k=" + report.get("top_k") + "): "
                + ratioLine("hit rate", map(retrieval.get("hit_rate_at_k")))
                + " · MRR " + retrieval.get("mrr")
                + " · media " + retrieval.get("mean_ms") + " ms");
        lines.add("Respuestas (" + report.get("repeats") + " repeticiones): "
                + String.join(" · ", List.of(
                        ratioLine("correctas", map(answers.get("runs_passed"))),
                        ratioLine("found", map(answers.get("found_correct"))),
                        ratioLine("contenido", map(answers.get("content_correct"))))));
        lines.add(String.join(" · ", List.of(
                ratioLine("abstención", map(answers.get("abstention"))),
                ratioLine("versión vigente", map(answers.get("current_version"))),
                ratioLine("privacidad", map(answers.get("privacy"))))));
        lines.add(" #  categoría  pasa  estable  rango");
        for (Object raw : list(report.get("questions"))) {
            Map<String, Object> result = map(raw);
            List<?> runs = list(result.get("runs"));
            long passed = runs.stream().map(EvalRunner::map).filter(run -> bool(run.get("passed"))).count();
            Object rank = map(result.get("retrieval")).get("first_hit_rank");
            String stable = bool(result.get("stable")) ? "sí" : "NO";
            lines.add(String.format(Locale.ROOT, "%2d  %-9s  %d/%d   %-7s  %s",
                    ((Number) result.get("id")).intValue(),
                    result.get("category"),
                    passed,
                    runs.size(),
                    stable,
                    rank == null ? "-" : rank));
        }
        Map<String, Object> faithfulness = map(summary.get("faithfulness"));
        if (((Number) faithfulness.get("judged")).intValue() > 0) {
            Object unsupported = faithfulness.get("with_unsupported_claims");
            lines.add("Fidelidad: media " + faithfulness.get("mean_score")
                    + " en " + faithfulness.get("judged") + " respuestas · "
                    + "con afirmaciones no apoyadas: "
                    + (list(unsupported).isEmpty() ? "ninguna" : unsupported)
                    + " · errores del juez: " + faithfulness.get("judge_errors"));
        }
        List<?> unstable = list(summary.get("unstable_questions"));
        lines.add("Inestables: " + (unstable.isEmpty() ? "ninguna" : unstable)
                + " · Errores: " + summary.get("errors"));
        return String.join("\n", lines);
    }

    private static Map<String, Object> faithfulness(List<Map<String, Object>> results) {
        List<FaithfulnessPair> judged = new ArrayList<>();
        for (Map<String, Object> result : results) {
            for (Object raw : list(result.get("runs"))) {
                Map<String, Object> run = map(raw);
                if (run.containsKey("faithfulness")) {
                    judged.add(new FaithfulnessPair(result, map(run.get("faithfulness"))));
                }
            }
        }
        List<Double> scored = judged.stream()
                .map(pair -> pair.verdict.get("score"))
                .filter(Objects::nonNull)
                .map(value -> ((Number) value).doubleValue())
                .toList();
        TreeSet<Object> unsupported = new TreeSet<>();
        for (FaithfulnessPair pair : judged) {
            if (!list(pair.verdict.get("unsupported_claims")).isEmpty()) {
                unsupported.add(pair.result.get("id"));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("judged", judged.size());
        out.put("mean_score", scored.isEmpty()
                ? null
                : round(scored.stream().mapToDouble(Double::doubleValue).sum() / scored.size(), 3));
        out.put("with_unsupported_claims", List.copyOf(unsupported));
        out.put("judge_errors", (int) judged.stream().filter(pair -> pair.verdict.containsKey("error")).count());
        return out;
    }

    private static Map<String, Object> count(List<RunPair> runs, BiPredicate<Map<String, Object>, Map<String, Object>> predicate) {
        List<RunPair> selected = runs.stream()
                .filter(pair -> predicate.test(pair.result, pair.run))
                .toList();
        int hits = (int) selected.stream().filter(pair -> bool(pair.run.get("passed"))).count();
        return ratio(hits, selected.size());
    }

    private static Map<String, Object> ratio(int hits, int total) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("hits", hits);
        map.put("total", total);
        map.put("rate", total == 0 ? null : round(hits / (double) total, 3));
        return map;
    }

    private static String ratioLine(String name, Map<String, Object> item) {
        Object rateValue = item.get("rate");
        String rate = rateValue == null
                ? "-"
                : String.format(Locale.ROOT, "%.2f", ((Number) rateValue).doubleValue());
        return name + " " + item.get("hits") + "/" + item.get("total") + " (" + rate + ")";
    }

    static double round(double value, int digits) {
        double scale = Math.pow(10, digits);
        return Math.round(value * scale) / scale;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    private static List<?> list(Object value) {
        return value == null ? List.of() : (List<?>) value;
    }

    private static boolean bool(Object value) {
        return Boolean.TRUE.equals(value);
    }

    private static void sleepSeconds(double seconds) {
        try {
            Thread.sleep(Math.round(seconds * 1000.0));
        }
        catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("evaluation delay interrupted", exception);
        }
    }

    private static double nowSeconds() {
        return System.nanoTime() / 1_000_000_000.0;
    }

    private record RunPair(Map<String, Object> result, Map<String, Object> run) {
    }

    private record FaithfulnessPair(Map<String, Object> result, Map<String, Object> verdict) {
    }
}
