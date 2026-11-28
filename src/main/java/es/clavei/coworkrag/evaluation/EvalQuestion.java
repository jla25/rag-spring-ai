package es.clavei.coworkrag.evaluation;

import java.util.List;
import java.util.Set;

/** Pregunta de un conjunto de evaluación y lo que cuenta como respuesta correcta. */
public record EvalQuestion(
        int id,
        String category,
        String question,
        List<String> expectedDocs,
        boolean expectedFound,
        List<List<String>> expectedContent,
        List<String> forbiddenContent,
        List<String> forbiddenDocs,
        boolean currentVersion,
        List<String> expectedRedactions) {

    private static final Set<String> CATEGORIES = Set.of(
            "nominal", "limite", "trampa", "lexico", "condicion", "ajena");

    public EvalQuestion {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question must not be blank");
        }
        if (!CATEGORIES.contains(category)) {
            throw new IllegalArgumentException("unknown category: " + category);
        }
        expectedDocs = copy(expectedDocs);
        expectedContent = expectedContent == null
                ? List.of()
                : expectedContent.stream().map(EvalQuestion::copy).toList();
        forbiddenContent = copy(forbiddenContent);
        forbiddenDocs = copy(forbiddenDocs);
        expectedRedactions = copy(expectedRedactions);
    }

    public EvalQuestion withId(int id) {
        return new EvalQuestion(
                id, category, question, expectedDocs, expectedFound, expectedContent,
                forbiddenContent, forbiddenDocs, currentVersion, expectedRedactions);
    }

    public EvalQuestion withQuestion(String question) {
        return new EvalQuestion(
                id, category, question, expectedDocs, expectedFound, expectedContent,
                forbiddenContent, forbiddenDocs, currentVersion, expectedRedactions);
    }

    private static List<String> copy(List<String> values) {
        return values == null ? List.of() : List.copyOf(values);
    }
}
