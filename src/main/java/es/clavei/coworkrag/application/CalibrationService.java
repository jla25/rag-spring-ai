package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.error.EvalNotFoundException;
import es.clavei.coworkrag.evaluation.Calibration;
import es.clavei.coworkrag.evaluation.EvalDatasets;
import es.clavei.coworkrag.evaluation.EvalQuestion;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Calibra el umbral del perfil activo. No llama al LLM. */
public final class CalibrationService {

    private static final List<String> DEFAULT_DATASETS = List.of("main", "lexical", "conditions");

    private final RetrievalService retrieval;
    private final Path datasetsPath;
    private final EvalConfigPhoto photo;
    private final String promptVersion;
    private final int topK;
    private final Double threshold;

    public CalibrationService(
            RetrievalService retrieval,
            Path datasetsPath,
            EvalConfigPhoto photo,
            String promptVersion,
            int topK,
            Double threshold) {
        this.retrieval = retrieval;
        this.datasetsPath = datasetsPath;
        this.photo = photo;
        this.promptVersion = promptVersion;
        this.topK = topK;
        this.threshold = threshold;
    }

    public Map<String, Object> calibrate(List<String> datasets, List<String> offTopic) {
        List<String> names = datasets == null || datasets.isEmpty() ? DEFAULT_DATASETS : List.copyOf(datasets);
        List<EvalQuestion> domain = new ArrayList<>();
        for (String name : names) {
            domain.addAll(load(name));
        }
        List<Calibration.Score> ajenas = new ArrayList<>();
        for (String question : offTopicQuestions(offTopic)) {
            ajenas.add(score(question));
        }
        List<Calibration.Score> unanswerable = new ArrayList<>();
        List<Calibration.Score> answerable = new ArrayList<>();
        for (EvalQuestion question : domain) {
            Calibration.Score scored = score(question.question());
            if (question.expectedFound()) {
                answerable.add(scored);
            } else {
                unanswerable.add(scored);
            }
        }
        Calibration.Proposal proposal = Calibration.propose(
                new Calibration.Group(ajenas),
                new Calibration.Group(unanswerable),
                new Calibration.Group(answerable));
        Map<String, Object> config = this.photo.take(this.promptVersion, "vector", this.topK, this.threshold, false);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("embeddings_provider", config.get("embeddings_provider"));
        body.put("embeddings_model", config.get("embeddings_model"));
        body.put("embeddings_dimension", config.get("embeddings_dimension"));
        body.put("top_k", this.topK);
        body.putAll(Calibration.toMap(proposal));
        return body;
    }

    private List<String> offTopicQuestions(List<String> offTopic) {
        if (offTopic != null && !offTopic.isEmpty()) {
            return offTopic.stream().map(value -> value == null ? "" : value.strip()).filter(text -> !text.isEmpty()).toList();
        }
        return load("offtopic").stream().map(EvalQuestion::question).toList();
    }

    private List<EvalQuestion> load(String dataset) {
        Path path = this.datasetsPath.resolve(dataset + ".json");
        if (!Files.isRegularFile(path)) {
            throw new EvalNotFoundException("evaluation dataset not found: " + dataset);
        }
        return EvalDatasets.loadQuestions(path);
    }

    private Calibration.Score score(String question) {
        Double best = this.retrieval.retrieve(question, this.topK, "vector").bestSimilarity();
        return new Calibration.Score(question, best);
    }
}
