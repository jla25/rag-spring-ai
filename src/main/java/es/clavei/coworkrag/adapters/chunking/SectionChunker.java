package es.clavei.coworkrag.adapters.chunking;

import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.model.DocumentMetadata;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.port.Chunker;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Trocea por secciones. No parte una tabla ni un elemento de lista.
 * Los tokens se estiman como palabras × 1,3, igual que en Python.
 */
public final class SectionChunker implements Chunker {

    private static final double TOKENS_PER_WORD = 1.3;
    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(\\S.*)$");
    private static final Pattern PAGE_MARKER = Pattern.compile("^<!-- page: (\\d+) -->$");
    private static final Pattern LIST_ITEM = Pattern.compile("^(- |\\d+[.)] )");

    private final int maxTokens;
    private final int overlapTokens;

    public SectionChunker(int maxTokens, int overlapTokens) {
        if (overlapTokens >= maxTokens) {
            throw new IllegalArgumentException("overlap_tokens must be smaller than max_tokens");
        }
        this.maxTokens = maxTokens;
        this.overlapTokens = overlapTokens;
    }

    /** Estimación independiente del tokenizador: {@code ceil(palabras × 1,3)}. */
    public static int estimateTokens(String text) {
        if (text == null) {
            return 0;
        }
        String stripped = text.strip();
        if (stripped.isEmpty()) {
            return 0;
        }
        return (int) Math.ceil(stripped.split("\\s+").length * TOKENS_PER_WORD);
    }

    @Override
    public List<Chunk> split(Document document) {
        String context = contextLine(document);
        List<Chunk> chunks = new ArrayList<>();
        for (Section section : sections(document)) {
            String title = String.join(" > ", section.path);
            for (String body : pieces(section.lines, bodyBudget(context, title))) {
                chunks.add(new Chunk(
                        document.docId() + "#" + chunks.size(),
                        document.docId(),
                        chunks.size(),
                        title,
                        section.page,
                        context + "\nSección: " + title + "\n\n" + body));
            }
        }
        return List.copyOf(chunks);
    }

    private static String contextLine(Document document) {
        DocumentMetadata meta = document.metadata();
        List<String> parts = new ArrayList<>();
        parts.add("Documento: " + document.title());
        String version = (meta.version() == null || meta.version().isEmpty()) ? null : "v" + meta.version();
        boolean hasCode = meta.code() != null && !meta.code().isEmpty();
        if (hasCode || version != null) {
            List<String> codeVersion = new ArrayList<>(2);
            if (hasCode) {
                codeVersion.add(meta.code());
            }
            if (version != null) {
                codeVersion.add(version);
            }
            parts.add(String.join(" ", codeVersion));
        }
        if (meta.owner() != null && !meta.owner().isEmpty()) {
            parts.add("Responsable: " + meta.owner());
        }
        if (document.status() == DocumentStatus.OBSOLETE) {
            parts.add("OBSOLETO: reemplazado por una versión vigente");
        }
        return String.join(" \u00b7 ", parts);
    }

    private int bodyBudget(String context, String title) {
        return Math.max(maxTokens - estimateTokens(context + " Sección: " + title), 1);
    }

    private static List<Section> sections(Document document) {
        List<Section> sections = new ArrayList<>();
        List<HeadingLevel> stack = new ArrayList<>();
        Integer page = null;
        Section current = new Section(List.of(document.title()), null);
        for (String line : splitLines(document.content())) {
            Matcher marker = PAGE_MARKER.matcher(line.strip());
            if (marker.matches()) {
                page = Integer.valueOf(marker.group(1));
                if (current.page == null) {
                    current.page = page;
                }
                continue;
            }
            Matcher heading = HEADING.matcher(line);
            if (heading.matches()) {
                int level = heading.group(1).length();
                String text = heading.group(2).strip();
                sections.add(current);
                if (level == 1) {
                    stack = new ArrayList<>();
                    current = new Section(List.of(text), page);
                    continue;
                }
                List<HeadingLevel> kept = new ArrayList<>();
                for (HeadingLevel entry : stack) {
                    if (entry.level < level) {
                        kept.add(entry);
                    }
                }
                kept.add(new HeadingLevel(level, text));
                stack = kept;
                List<String> path = new ArrayList<>();
                path.add(document.title());
                for (HeadingLevel entry : stack) {
                    path.add(entry.name);
                }
                current = new Section(path, page);
                continue;
            }
            current.lines.add(line);
        }
        sections.add(current);
        List<Section> withContent = new ArrayList<>();
        for (Section section : sections) {
            boolean any = false;
            for (String line : section.lines) {
                if (!line.strip().isEmpty()) {
                    any = true;
                    break;
                }
            }
            if (any) {
                withContent.add(section);
            }
        }
        return withContent;
    }

    private static String kind(String line) {
        if (line.stripLeading().startsWith("|")) {
            return "table";
        }
        if (LIST_ITEM.matcher(line).lookingAt()) {
            return "item";
        }
        return "text";
    }

    private static List<List<String>> blocks(List<String> lines) {
        List<List<String>> blocks = new ArrayList<>();
        String currentKind = null;
        for (String line : lines) {
            if (line.strip().isEmpty()) {
                currentKind = null;
                continue;
            }
            String kind = kind(line);
            boolean joins = ("table".equals(kind) && "table".equals(currentKind))
                    || ("text".equals(kind) && ("text".equals(currentKind) || "item".equals(currentKind)));
            if (joins) {
                blocks.get(blocks.size() - 1).add(line);
            } else {
                List<String> block = new ArrayList<>();
                block.add(line);
                blocks.add(block);
                currentKind = kind;
            }
        }
        return blocks;
    }

    private List<String> pieces(List<String> lines, int budget) {
        List<String> pieces = new ArrayList<>();
        List<String> current = new ArrayList<>();
        for (List<String> block : blocks(lines)) {
            String text = String.join("\n", block);
            if ("table".equals(kind(block.get(0))) && estimateTokens(text) > budget) {
                if (!current.isEmpty()) {
                    pieces.add(String.join("\n", current));
                    current = new ArrayList<>();
                }
                pieces.addAll(splitTable(block, budget));
                continue;
            }
            if (!current.isEmpty()) {
                List<String> combined = new ArrayList<>(current);
                combined.add(text);
                if (estimateTokens(String.join("\n", combined)) > budget) {
                    String overlap = overlap(String.join("\n", current));
                    pieces.add(String.join("\n", current));
                    boolean fits = !overlap.isEmpty() && estimateTokens(overlap + "\n" + text) <= budget;
                    current = new ArrayList<>();
                    if (fits) {
                        current.add(overlap);
                    }
                    current.add(text);
                } else {
                    current.add(text);
                }
            } else {
                current.add(text);
            }
        }
        if (!current.isEmpty()) {
            pieces.add(String.join("\n", current));
        }
        return pieces;
    }

    private String overlap(String text) {
        if (overlapTokens == 0) {
            return "";
        }
        String stripped = text.strip();
        String[] words = stripped.isEmpty() ? new String[0] : stripped.split("\\s+");
        int count = Math.max((int) (overlapTokens / TOKENS_PER_WORD), 1);
        if (words.length <= count) {
            return "";
        }
        StringBuilder suffix = new StringBuilder();
        for (int index = words.length - count; index < words.length; index++) {
            if (!suffix.isEmpty()) {
                suffix.append(' ');
            }
            suffix.append(words[index]);
        }
        return "\u2026 " + suffix;
    }

    private static List<String> splitTable(List<String> block, int budget) {
        boolean hasSeparator = block.size() >= 2 && isMarkdownSeparator(block.get(1));
        int headerSize = hasSeparator ? 2 : 1;
        List<String> header = block.subList(0, headerSize);
        List<String> rows = block.subList(headerSize, block.size());
        List<String> pieces = new ArrayList<>();
        List<String> current = new ArrayList<>();
        for (String row : rows) {
            List<String> candidate = new ArrayList<>(header);
            candidate.addAll(current);
            candidate.add(row);
            if (!current.isEmpty() && estimateTokens(String.join("\n", candidate)) > budget) {
                List<String> piece = new ArrayList<>(header);
                piece.addAll(current);
                pieces.add(String.join("\n", piece));
                current = new ArrayList<>();
                current.add(row);
            } else {
                current.add(row);
            }
        }
        if (!current.isEmpty()) {
            List<String> piece = new ArrayList<>(header);
            piece.addAll(current);
            pieces.add(String.join("\n", piece));
        }
        return pieces;
    }

    private static boolean isMarkdownSeparator(String row) {
        String stripped = row.replace("|", "").strip();
        for (int index = 0; index < stripped.length(); index++) {
            char character = stripped.charAt(index);
            if (character != '-' && character != ' ') {
                return false;
            }
        }
        return true;
    }

    /** Como {@code str.splitlines()}: un salto final no deja una línea vacía de más. */
    private static List<String> splitLines(String content) {
        if (content == null || content.isEmpty()) {
            return List.of();
        }
        String[] parts = content.split("\\R", -1);
        List<String> lines = new ArrayList<>(parts.length);
        for (String part : parts) {
            lines.add(part);
        }
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }

    private static final class Section {
        private final List<String> path;
        private Integer page;
        private final List<String> lines = new ArrayList<>();

        private Section(List<String> path, Integer page) {
            this.path = List.copyOf(path);
            this.page = page;
        }
    }

    private record HeadingLevel(int level, String name) {
    }
}
