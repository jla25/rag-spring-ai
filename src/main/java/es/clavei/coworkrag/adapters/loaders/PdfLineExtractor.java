package es.clavei.coworkrag.adapters.loaders;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * Extrae líneas (texto, tamaño, x, y, negrita, bloque) a partir de los glifos.
 * El bloque sube cuando el hueco vertical deja de ser un simple ajuste de
 * línea, equivalente a {@code writeParagraphSeparator}. La heurística de
 * Markdown vive en {@link PdfNormalizer}.
 */
final class PdfLineExtractor extends PDFTextStripper {

    private static final double SAME_ROW_TOLERANCE = 3.0;
    private static final double CELL_GAP = 8.0;
    private static final double WRAP_Y_GAP = 15.0;
    private static final String BULLET = "\u2022";
    private static final Pattern LIST_MARKER = Pattern.compile("^\\d+[.)]$");

    private final List<Glyph> glyphs = new ArrayList<>();

    PdfLineExtractor() {
        setSortByPosition(false);
    }

    List<PdfLine> extract(PDDocument document, int pageNumber) throws IOException {
        this.glyphs.clear();
        setStartPage(pageNumber);
        setEndPage(pageNumber);
        writeText(document, Writer.nullWriter());
        return toLines();
    }

    @Override
    protected void writePage() {
        // Las líneas se arman con los glifos de processTextPosition, no con writeString.
    }

    @Override
    protected void processTextPosition(TextPosition text) {
        super.processTextPosition(text);
        String unicode = text.getUnicode();
        if (unicode == null || unicode.isEmpty()) {
            return;
        }
        this.glyphs.add(new Glyph(
                text.getXDirAdj(),
                text.getXDirAdj() + text.getWidthDirAdj(),
                text.getYDirAdj(),
                text.getHeightDir(),
                text.getFontSizeInPt(),
                isBold(text),
                unicode,
                text.getWidthOfSpace()));
    }

    private List<PdfLine> toLines() {
        List<List<Glyph>> visualLines = new ArrayList<>();
        List<Glyph> current = new ArrayList<>();
        Glyph previous = null;
        for (Glyph glyph : this.glyphs) {
            if (previous != null && !sameVisualLine(previous, glyph)) {
                visualLines.add(current);
                current = new ArrayList<>();
            }
            current.add(glyph);
            previous = glyph;
        }
        if (!current.isEmpty()) {
            visualLines.add(current);
        }
        List<PdfLine> raw = new ArrayList<>();
        boolean pendingBullet = false;
        for (List<Glyph> visualLine : visualLines) {
            for (List<Glyph> cell : splitCells(visualLine)) {
                PdfLine line = toLine(cell, 0);
                if (line.text().strip().isEmpty()) {
                    continue;
                }
                if (line.text().strip().equals(BULLET)) {
                    pendingBullet = true;
                    continue;
                }
                if (pendingBullet) {
                    raw.add(new PdfLine(
                            0,
                            line.x0(),
                            line.x1(),
                            line.y0(),
                            0.0,
                            line.bold(),
                            "- " + line.text().strip()));
                    pendingBullet = false;
                } else {
                    raw.add(line);
                }
            }
        }
        return assignBlocks(raw);
    }

    private static List<PdfLine> assignBlocks(List<PdfLine> raw) {
        List<PdfLine> lines = new ArrayList<>();
        int block = 0;
        PdfLine previous = null;
        for (PdfLine line : raw) {
            if (previous != null && !sameParagraph(previous, line)) {
                block++;
            }
            lines.add(new PdfLine(
                    block, line.x0(), line.x1(), line.y0(), line.size(), line.bold(), line.text()));
            previous = line;
        }
        return lines;
    }

    private static boolean sameParagraph(PdfLine previous, PdfLine line) {
        double gap = Math.abs(line.y0() - previous.y0());
        double limit = Math.max(WRAP_Y_GAP, 1.5 * Math.max(previous.size(), line.size()));
        return gap <= limit;
    }

    private static boolean sameVisualLine(Glyph previous, Glyph current) {
        if (Math.abs(current.y0 - previous.y0) <= SAME_ROW_TOLERANCE) {
            return true;
        }
        return overlap(previous.y0, previous.height, current.y0, current.height);
    }

    private static boolean overlap(double y1, double height1, double y2, double height2) {
        return Math.abs(y1 - y2) < 0.1
                || (y2 <= y1 && y2 >= y1 - height1)
                || (y1 <= y2 && y1 >= y2 - height2);
    }

    private static List<List<Glyph>> splitCells(List<Glyph> visualLine) {
        List<Glyph> ordered = new ArrayList<>(visualLine);
        ordered.sort(Comparator.comparingDouble(glyph -> glyph.x0));
        List<List<Glyph>> cells = new ArrayList<>();
        List<Glyph> current = new ArrayList<>();
        Glyph previous = null;
        for (Glyph glyph : ordered) {
            if (glyph.unicode.strip().equals(BULLET)) {
                if (!current.isEmpty()) {
                    cells.add(current);
                    current = new ArrayList<>();
                }
                cells.add(List.of(glyph));
                previous = glyph;
                continue;
            }
            if (previous != null
                    && glyph.x0 - previous.x1 > cellGap(previous, glyph)
                    && !isListMarker(current)) {
                cells.add(current);
                current = new ArrayList<>();
            }
            current.add(glyph);
            previous = glyph;
        }
        if (!current.isEmpty()) {
            cells.add(current);
        }
        return cells;
    }

    private static boolean isListMarker(List<Glyph> cell) {
        StringBuilder text = new StringBuilder();
        for (Glyph glyph : cell) {
            text.append(glyph.unicode);
        }
        String stripped = text.toString().strip();
        return LIST_MARKER.matcher(stripped).matches();
    }

    private static double cellGap(Glyph previous, Glyph current) {
        double space = Math.max(Math.max(previous.spaceWidth, current.spaceWidth), 1.0);
        return Math.max(CELL_GAP, 1.5 * space);
    }

    private static PdfLine toLine(List<Glyph> glyphs, int block) {
        List<Glyph> ordered = new ArrayList<>(glyphs);
        ordered.sort(Comparator.comparingDouble(glyph -> glyph.x0));
        StringBuilder text = new StringBuilder();
        double x0 = Double.POSITIVE_INFINITY;
        double x1 = Double.NEGATIVE_INFINITY;
        double y0 = Double.POSITIVE_INFINITY;
        boolean voted = false;
        boolean bold = true;
        List<Span> spans = new ArrayList<>();
        Glyph previous = null;
        for (Glyph glyph : ordered) {
            if (previous != null
                    && glyph.x0 - previous.x1 > 0.4
                    && !glyph.unicode.startsWith(" ")
                    && (text.length() == 0 || text.charAt(text.length() - 1) != ' ')) {
                text.append(' ');
            }
            text.append(glyph.unicode);
            x0 = Math.min(x0, glyph.x0);
            x1 = Math.max(x1, glyph.x1);
            y0 = Math.min(y0, glyph.y0);
            spans.add(new Span(glyph.unicode, glyph.size));
            if (!glyph.unicode.strip().isEmpty()) {
                voted = true;
                if (!glyph.bold) {
                    bold = false;
                }
            }
            previous = glyph;
        }
        return new PdfLine(block, x0, x1, y0, dominantSize(spans), voted && bold, text.toString());
    }

    private static double dominantSize(List<Span> spans) {
        Map<Double, Integer> weights = new HashMap<>();
        for (Span span : spans) {
            double size = Math.round(span.size * 10.0d) / 10.0d;
            weights.merge(size, span.text.strip().length(), Integer::sum);
        }
        return weights.entrySet().stream()
                .max(Comparator
                        .comparingInt(Map.Entry<Double, Integer>::getValue)
                        .thenComparingDouble(Map.Entry::getKey))
                .map(Map.Entry::getKey)
                .orElse(0.0);
    }

    private static boolean isBold(TextPosition position) {
        PDFont font = position.getFont();
        if (font == null) {
            return false;
        }
        String name = font.getName();
        PDFontDescriptor descriptor = font.getFontDescriptor();
        if (descriptor != null) {
            if (descriptor.getFontWeight() >= 700.0f) {
                return true;
            }
            if (descriptor.getFontName() != null) {
                name = descriptor.getFontName();
            }
        }
        return name != null && name.toLowerCase(Locale.ROOT).contains("bold");
    }

    private record Glyph(
            double x0,
            double x1,
            double y0,
            double height,
            double size,
            boolean bold,
            String unicode,
            double spaceWidth) {
    }

    private record Span(String text, double size) {
    }
}

/** Una línea extraída, equivalentes a {@code _Line} de Python. */
record PdfLine(int block, double x0, double x1, double y0, double size, boolean bold, String text) {
}
