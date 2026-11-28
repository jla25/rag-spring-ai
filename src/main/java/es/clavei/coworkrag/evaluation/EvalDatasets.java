package es.clavei.coworkrag.evaluation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Carga y valida un conjunto JSON de evaluación. */
public final class EvalDatasets {

    private static final Set<String> KNOWN_FIELDS = Set.of(
            "id",
            "category",
            "question",
            "expected_docs",
            "expected_found",
            "expected_content",
            "forbidden_content",
            "forbidden_docs",
            "current_version",
            "expected_redactions");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private EvalDatasets() {
    }

    public static Map<String, Object> read(Path path) {
        try {
            return JSON.readValue(Files.readAllBytes(path), new TypeReference<Map<String, Object>>() {
            });
        }
        catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        catch (JacksonException exception) {
            throw new IllegalArgumentException("invalid evaluation dataset: " + path, exception);
        }
    }

    public static List<EvalQuestion> loadQuestions(Path path) {
        Map<String, Object> file = read(path);
        Object rawQuestions = file.get("questions");
        if (!(rawQuestions instanceof List<?> items)) {
            throw new IllegalArgumentException("evaluation dataset has no questions: " + path);
        }
        List<EvalQuestion> questions = new ArrayList<>();
        for (Object item : items) {
            questions.add(parseQuestion(item));
        }
        List<Integer> ids = questions.stream().map(EvalQuestion::id).toList();
        if (ids.size() != new LinkedHashSet<>(ids).size()) {
            throw new IllegalArgumentException("Duplicated question ids in " + path);
        }
        return List.copyOf(questions);
    }

    public static EvalQuestion parseQuestion(String json) {
        return parseQuestion(JSON.readValue(json, new TypeReference<Map<String, Object>>() {
        }));
    }

    @SuppressWarnings("unchecked")
    static EvalQuestion parseQuestion(Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("question must be an object");
        }
        Map<String, Object> fields = (Map<String, Object>) map;
        for (String key : fields.keySet()) {
            if (!KNOWN_FIELDS.contains(key)) {
                throw new IllegalArgumentException("Unknown field: " + key);
            }
        }
        if (!fields.containsKey("id") || !fields.containsKey("category")
                || !fields.containsKey("question") || !fields.containsKey("expected_found")) {
            throw new IllegalArgumentException("question is missing a required field");
        }
        return new EvalQuestion(
                ((Number) fields.get("id")).intValue(),
                (String) fields.get("category"),
                (String) fields.get("question"),
                strings(fields.get("expected_docs")),
                (Boolean) fields.get("expected_found"),
                groups(fields.get("expected_content")),
                strings(fields.get("forbidden_content")),
                strings(fields.get("forbidden_docs")),
                Boolean.TRUE.equals(fields.get("current_version")),
                strings(fields.get("expected_redactions")));
    }

    private static List<String> strings(Object value) {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> items)) {
            throw new IllegalArgumentException("expected a list of strings");
        }
        return items.stream().map(String::valueOf).toList();
    }

    private static List<List<String>> groups(Object value) {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> items)) {
            throw new IllegalArgumentException("expected a list of string groups");
        }
        return items.stream().map(EvalDatasets::strings).toList();
    }
}
