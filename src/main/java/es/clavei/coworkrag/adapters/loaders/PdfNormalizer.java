package es.clavei.coworkrag.adapters.loaders;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Heurística de {@code pdf.py}: títulos por tamaño, viñetas, tablas por columnas
 * y unión de líneas del mismo bloque. No importa PDFBox.
 */
final class PdfNormalizer {

    private static final double TITLE_MIN_SIZE = 20.0;
    private static final double HEADING_MIN_SIZE = 15.0;
    private static final double SAME_ROW_TOLERANCE = 3.0;
    private static final double SAME_COLUMN_TOLERANCE = 6.0;
    private static final Pattern LIST_ITEM = Pattern.compile("^(- |\\d+[.)] )");
    private static final Pattern EXTRA_NEWLINES = Pattern.compile("\n{3,}");

    private PdfNormalizer() {
    }

    static String normalizePage(List<PdfLine> lines, int pageNumber) {
        List<String> output = new ArrayList<>();
        output.add(PdfLoader.pageMarker(pageNumber));
        Table table = null;
        Integer previousBlock = null;
        int index = 0;
        while (index < lines.size()) {
            PdfLine line = lines.get(index);
            if (table != null && endsTable(table, line)) {
                output.addAll(closeTable(table));
                table = null;
            }
            if (table != null) {
                addToTable(table, line);
                index++;
                continue;
            }
            List<PdfLine> header = headerRow(lines, index);
            if (!header.isEmpty()) {
                List<String> cells = new ArrayList<>();
                for (PdfLine cell : header) {
                    cells.add(cell.text().strip());
                }
                output.add("");
                output.add(markdownRow(cells));
                output.add(markdownRow(Collections.nCopies(cells.size(), "---")));
                table = new Table(header.size(), header.get(header.size() - 1));
                index += header.size();
                continue;
            }
            List<PdfLine> row = new ArrayList<>();
            row.add(line);
            while (index + row.size() < lines.size()
                    && sameRow(row.get(row.size() - 1), lines.get(index + row.size()))) {
                row.add(lines.get(index + row.size()));
            }
            FormattedRow formatted = formatRow(row);
            if ("text".equals(formatted.kind)
                    && continues(output, formatted.text, line.block(), previousBlock)) {
                int last = output.size() - 1;
                output.set(last, output.get(last) + " " + formatted.text);
            } else if ("heading".equals(formatted.kind)) {
                output.add("");
                output.add(formatted.text);
                output.add("");
            } else {
                output.add(formatted.text);
            }
            previousBlock = line.block();
            index += row.size();
        }
        if (table != null) {
            output.addAll(closeTable(table));
        }
        return EXTRA_NEWLINES.matcher(String.join("\n", output)).replaceAll("\n\n");
    }

    private static boolean continues(
            List<String> output, String text, int block, Integer previousBlock) {
        if (previousBlock == null || previousBlock != block || output.isEmpty()) {
            return false;
        }
        String last = output.get(output.size() - 1);
        if (last.isEmpty() || last.startsWith("#") || last.startsWith("|") || last.startsWith("<!--")) {
            return false;
        }
        return !LIST_ITEM.matcher(text).lookingAt();
    }

    private static String markdownRow(List<String> cells) {
        return "| " + String.join(" | ", cells) + " |";
    }

    private static boolean sameRow(PdfLine previous, PdfLine line) {
        return Math.abs(line.y0() - previous.y0()) <= SAME_ROW_TOLERANCE;
    }

    private static List<PdfLine> headerRow(List<PdfLine> lines, int index) {
        List<PdfLine> row = new ArrayList<>();
        row.add(lines.get(index));
        while (index + row.size() < lines.size()
                && sameRow(row.get(row.size() - 1), lines.get(index + row.size()))) {
            row.add(lines.get(index + row.size()));
        }
        if (row.size() >= 2 && row.stream().allMatch(PdfLine::bold)) {
            return row;
        }
        return List.of();
    }

    private static FormattedRow formatRow(List<PdfLine> row) {
        String text = row.get(0).text();
        for (int i = 1; i < row.size(); i++) {
            String cell = row.get(i).text();
            text += cell.startsWith(" ") ? cell : " | " + cell.strip();
        }
        text = text.strip();
        double size = row.get(0).size();
        if (size >= TITLE_MIN_SIZE) {
            return new FormattedRow("# " + text, "heading");
        }
        if (size >= HEADING_MIN_SIZE) {
            return new FormattedRow("## " + text, "heading");
        }
        return new FormattedRow(text, "text");
    }

    private static boolean endsTable(Table table, PdfLine line) {
        if (line.size() >= HEADING_MIN_SIZE) {
            return true;
        }
        if (table.leftX == null || table.columns.size() < 2) {
            return false;
        }
        List<Double> sorted = new ArrayList<>(table.columns);
        Collections.sort(sorted);
        double secondColumn = sorted.get(1);
        boolean startsLeft = Math.abs(line.x0() - table.leftX) <= SAME_COLUMN_TOLERANCE;
        return startsLeft && line.x1() > secondColumn;
    }

    private static double column(Table table, double x0) {
        for (double existing : table.columns) {
            if (Math.abs(existing - x0) <= SAME_COLUMN_TOLERANCE) {
                return existing;
            }
        }
        table.columns.add(x0);
        return x0;
    }

    private static void addToTable(Table table, PdfLine line) {
        PdfLine previous = table.last;
        table.last = line;
        if (previous != null && sameRow(previous, line) && line.text().startsWith(" ")) {
            if (table.lastColumn != null && table.row.containsKey(table.lastColumn)) {
                table.row.put(table.lastColumn, table.row.get(table.lastColumn) + line.text());
            }
            return;
        }
        if (table.leftX == null) {
            table.leftX = line.x0();
        }
        double column = column(table, line.x0());
        table.lastColumn = column;
        String text = line.text().strip();
        if (column == column(table, table.leftX)) {
            flushRow(table);
            table.row = new HashMap<>();
            table.row.put(column, text);
            for (PendingCell pending : table.pending) {
                table.row.put(pending.column, pending.text);
            }
            table.pending = new ArrayList<>();
        } else if (!table.row.containsKey(column)) {
            table.row.put(column, text);
        } else if (!table.row.get(column).endsWith(".")) {
            table.row.put(column, table.row.get(column) + " " + text);
        } else {
            table.pending.add(new PendingCell(column, text));
        }
    }

    private static void flushRow(Table table) {
        if (!table.row.isEmpty()) {
            List<Double> keys = new ArrayList<>(table.row.keySet());
            Collections.sort(keys);
            List<String> cells = new ArrayList<>();
            for (double key : keys) {
                cells.add(table.row.get(key));
            }
            while (cells.size() < table.width) {
                cells.add("");
            }
            table.rows.add(cells);
        }
        table.row = new HashMap<>();
    }

    private static List<String> closeTable(Table table) {
        flushRow(table);
        for (PendingCell pending : table.pending) {
            List<String> cells = new ArrayList<>();
            cells.add(pending.text);
            while (cells.size() < table.width) {
                cells.add("");
            }
            table.rows.add(cells);
        }
        List<String> output = new ArrayList<>();
        for (List<String> cells : table.rows) {
            output.add(markdownRow(cells));
        }
        output.add("");
        return output;
    }

    private static final class Table {
        Double leftX;
        final List<Double> columns = new ArrayList<>();
        Map<Double, String> row = new HashMap<>();
        List<PendingCell> pending = new ArrayList<>();
        final int width;
        final List<List<String>> rows = new ArrayList<>();
        PdfLine last;
        Double lastColumn;

        Table(int width, PdfLine last) {
            this.width = width;
            this.last = last;
        }
    }

    private record PendingCell(double column, String text) {
    }

    private record FormattedRow(String text, String kind) {
    }
}
