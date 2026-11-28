package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.error.ConfigurationException;
import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Rellena plantillas versionadas. Un solo paso: el texto no se vuelve a expandir. */
public final class Prompting {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([a-z_]+)\\}\\}");

    private Prompting() {
    }

    public static String formatContext(List<RetrievedChunk> chunks) {
        return chunks.stream()
                .map(chunk -> "[chunk_id: " + chunk.chunk().chunkId() + "]\n" + chunk.chunk().text())
                .collect(Collectors.joining("\n\n---\n\n"));
    }

    public static String fillTemplate(String template, Map<String, String> values) {
        Matcher finder = PLACEHOLDER.matcher(template);
        Set<String> inTemplate = new LinkedHashSet<>();
        while (finder.find()) {
            inTemplate.add(finder.group(1));
        }
        Set<String> missing = new TreeSet<>(values.keySet());
        missing.removeAll(inTemplate);
        if (!missing.isEmpty()) {
            String listed = missing.stream().map(name -> "'" + name + "'").collect(Collectors.joining(", ", "[", "]"));
            throw new ConfigurationException("Prompt template lacks placeholders: " + listed);
        }
        Matcher replacer = PLACEHOLDER.matcher(template);
        StringBuilder filled = new StringBuilder();
        while (replacer.find()) {
            String name = replacer.group(1);
            String value = values.get(name);
            String replacement = value != null ? value : replacer.group(0);
            replacer.appendReplacement(filled, Matcher.quoteReplacement(replacement));
        }
        replacer.appendTail(filled);
        return filled.toString();
    }

    public static String buildAnswerPrompt(String template, String question, List<RetrievedChunk> chunks) {
        String text = question == null ? "" : question.strip();
        return fillTemplate(template, Map.of("context", formatContext(chunks), "question", text));
    }

    /** Prompt del juez: fragmentos citados y la respuesta a comprobar. */
    public static String buildJudgePrompt(String template, String answer, List<RetrievedChunk> sources) {
        String text = answer == null ? "" : answer.strip();
        return fillTemplate(template, Map.of("sources", formatContext(sources), "answer", text));
    }
}
