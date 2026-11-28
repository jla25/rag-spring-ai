package es.clavei.coworkrag.adapters.loaders;

import es.clavei.coworkrag.domain.model.DocumentMetadata;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Cabecera del documento: metadatos, no texto que se indexa. */
public final class HeaderParser {

    private static final int MAX_LINES_TO_SCAN = 6;
    private static final String[] HEADER_KEYS = {
        "Código:", "Versión", "Vigente desde:", "Vigente hasta:", "Última actualización:"
    };
    private static final Pattern CODE = Pattern.compile("^Código:\\s*(\\S+)");
    private static final Pattern VERSION = Pattern.compile("^Versión\\s+([\\d.]+)");
    private static final Pattern VALID_FROM = Pattern.compile("^Vigente desde:\\s*(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern VALID_TO = Pattern.compile("^Vigente hasta:\\s*(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern REPLACES = Pattern.compile("^Reemplaza a:\\s*(.+)$");
    private static final Pattern UPDATED_ON = Pattern.compile("^Última actualización:\\s*(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern OWNER = Pattern.compile("^Responsable:\\s*(.+)$");

    private HeaderParser() {
    }

    public record HeaderSplit(DocumentMetadata metadata, String remaining) {
    }

    /** Convierte una línea de cabecera en metadatos. Lo que no encaja se ignora. */
    public static DocumentMetadata parseLine(String line) {
        String code = null;
        String version = null;
        String replaces = null;
        String owner = null;
        LocalDate validFrom = null;
        LocalDate validTo = null;
        LocalDate updatedOn = null;
        boolean superseded = false;
        for (String rawPart : line.replace("**", "").split("·", -1)) {
            String part = rawPart.strip();
            Matcher matcher = CODE.matcher(part);
            if (code == null && matcher.lookingAt()) {
                code = matcher.group(1);
            } else if (version == null && (matcher = VERSION.matcher(part)).lookingAt()) {
                version = rstripDots(matcher.group(1));
            } else if (validFrom == null && (matcher = VALID_FROM.matcher(part)).lookingAt()) {
                validFrom = LocalDate.parse(matcher.group(1));
            } else if (validTo == null && (matcher = VALID_TO.matcher(part)).lookingAt()) {
                validTo = LocalDate.parse(matcher.group(1));
                superseded = superseded || part.contains("Reemplazada");
            } else if (replaces == null && (matcher = REPLACES.matcher(part)).lookingAt()) {
                replaces = matcher.group(1).strip();
            } else if (updatedOn == null && (matcher = UPDATED_ON.matcher(part)).lookingAt()) {
                updatedOn = LocalDate.parse(matcher.group(1));
            } else if (owner == null && (matcher = OWNER.matcher(part)).lookingAt()) {
                owner = matcher.group(1).strip();
            }
            if (part.contains("Reemplazada")) {
                superseded = true;
            }
        }
        return new DocumentMetadata(code, version, validFrom, validTo, replaces, owner, updatedOn, superseded);
    }

    /**
     * Busca la línea de cabecera cerca del principio, la interpreta y devuelve el
     * contenido sin ella.
     */
    public static HeaderSplit split(String content) {
        List<String> lines = splitLines(content);
        int limit = Math.min(MAX_LINES_TO_SCAN, lines.size());
        for (int index = 0; index < limit; index++) {
            if (isHeaderLine(lines.get(index))) {
                DocumentMetadata metadata = parseLine(lines.get(index));
                List<String> remaining = new ArrayList<>(lines.size() - 1);
                remaining.addAll(lines.subList(0, index));
                remaining.addAll(lines.subList(index + 1, lines.size()));
                return new HeaderSplit(metadata, String.join("\n", remaining).strip() + "\n");
            }
        }
        return new HeaderSplit(emptyMetadata(), content);
    }

    private static boolean isHeaderLine(String line) {
        String clean = line.replace("**", "").strip();
        for (String key : HEADER_KEYS) {
            if (clean.startsWith(key)) {
                return true;
            }
        }
        return false;
    }

    private static DocumentMetadata emptyMetadata() {
        return new DocumentMetadata(null, null, null, null, null, null, null, false);
    }

    private static String rstripDots(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '.') {
            end--;
        }
        return value.substring(0, end);
    }

    /** Equivale a {@code str.splitlines()} de Python, sin conservar el salto. */
    private static List<String> splitLines(String content) {
        List<String> lines = new ArrayList<>();
        int length = content.length();
        int start = 0;
        int index = 0;
        while (index < length) {
            int skip = lineBreakLength(content, index);
            if (skip > 0) {
                lines.add(content.substring(start, index));
                index += skip;
                start = index;
            } else {
                index++;
            }
        }
        if (start < length) {
            lines.add(content.substring(start));
        }
        return lines;
    }

    private static int lineBreakLength(String content, int index) {
        char character = content.charAt(index);
        if (character == '\r') {
            if (index + 1 < content.length() && content.charAt(index + 1) == '\n') {
                return 2;
            }
            return 1;
        }
        if (character == '\n'
                || character == '\u000B'
                || character == '\f'
                || character == '\u001C'
                || character == '\u001D'
                || character == '\u001E'
                || character == '\u0085'
                || character == '\u2028'
                || character == '\u2029') {
            return 1;
        }
        return 0;
    }
}
