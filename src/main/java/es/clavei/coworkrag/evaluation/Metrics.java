package es.clavei.coworkrag.evaluation;

import es.clavei.coworkrag.domain.model.Answer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Funciones puras que puntúan una recuperación o una respuesta contra sus expectativas. */
public final class Metrics {

    private Metrics() {
    }

    /** {@code 02-politica-vacaciones.md} coincide con el prefijo {@code 02}. */
    public static boolean docMatches(String docId, List<String> prefixes) {
        return prefixes.stream().anyMatch(prefix -> docId.startsWith(prefix + "-"));
    }

    /** Rango 1-based del primer fragmento de un documento esperado, o {@code null}. */
    public static Integer firstHitRank(List<String> retrievedDocIds, List<String> expected) {
        int rank = 1;
        for (String docId : retrievedDocIds) {
            if (docMatches(docId, expected)) {
                return rank;
            }
            rank++;
        }
        return null;
    }

    /** Cada grupo debe tener al menos una alternativa contenida en el texto (minúsculas). */
    public static boolean contentMatches(String text, List<List<String>> groups) {
        String lowered = text.toLowerCase(Locale.ROOT);
        return groups.stream().allMatch(group ->
                group.stream().anyMatch(alternative -> lowered.contains(alternative.toLowerCase(Locale.ROOT))));
    }

    /** Cada comprobación es verdadera si la respuesta cumple esa expectativa (o no aplica). */
    public static Map<String, Boolean> checkAnswer(EvalQuestion question, Answer answer) {
        List<String> sourceDocs = answer.sources().stream().map(source -> source.docId()).toList();
        String text = answer.answer().toLowerCase(Locale.ROOT);
        boolean expectsAnswer = question.expectedFound();
        Map<String, Boolean> checks = new LinkedHashMap<>();
        checks.put("found", answer.found() == expectsAnswer);
        checks.put("content", !expectsAnswer || contentMatches(answer.answer(), question.expectedContent()));
        checks.put("forbidden_content", question.forbiddenContent().stream()
                .noneMatch(item -> text.contains(item.toLowerCase(Locale.ROOT))));
        checks.put("sources", !expectsAnswer || sourceDocs.stream()
                .anyMatch(doc -> docMatches(doc, question.expectedDocs())));
        checks.put("forbidden_docs", sourceDocs.stream()
                .noneMatch(doc -> docMatches(doc, question.forbiddenDocs())));
        checks.put("redactions", sorted(answer.redactions()).equals(sorted(question.expectedRedactions())));
        return checks;
    }

    private static List<String> sorted(List<String> values) {
        return values.stream().sorted().toList();
    }
}
