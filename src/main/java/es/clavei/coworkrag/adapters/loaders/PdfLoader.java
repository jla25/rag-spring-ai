package es.clavei.coworkrag.adapters.loaders;

import es.clavei.coworkrag.domain.error.DocumentLoadException;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.port.DocumentLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

/** Lee PDF digitales y los normaliza a Markdown. */
public final class PdfLoader implements DocumentLoader {

    private final LocalDate today;

    public PdfLoader(LocalDate today) {
        this.today = today;
    }

    public static String pageMarker(int pageNumber) {
        return "<!-- page: " + pageNumber + " -->";
    }

    @Override
    public boolean supports(Path path) {
        Path fileName = path.getFileName();
        if (fileName == null) {
            return false;
        }
        String name = fileName.toString();
        int dot = name.lastIndexOf('.');
        if (dot < 0) {
            return false;
        }
        return name.substring(dot).toLowerCase(Locale.ROOT).equals(".pdf");
    }

    @Override
    public Document load(Path path) {
        String name = path.getFileName().toString();
        try {
            byte[] raw = Files.readAllBytes(path);
            List<String> pages = new ArrayList<>();
            try (PDDocument document = Loader.loadPDF(raw)) {
                PdfLineExtractor extractor = new PdfLineExtractor();
                int pageCount = document.getNumberOfPages();
                for (int number = 1; number <= pageCount; number++) {
                    pages.add(PdfNormalizer.normalizePage(extractor.extract(document, number), number));
                }
            }
            if (pages.stream().noneMatch(PdfLoader::hasMoreThanOneLine)) {
                throw new DocumentLoadException(name + ": no extractable text (scanned PDF?)");
            }
            LocalDate effectiveToday = this.today != null ? this.today : LocalDate.now();
            return DocumentAssembly.build(path, raw, String.join("\n\n", pages), effectiveToday);
        } catch (DocumentLoadException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw new DocumentLoadException(name + ": " + cause(ex), ex);
        }
    }

    private static boolean hasMoreThanOneLine(String page) {
        if (page.isEmpty()) {
            return false;
        }
        String[] parts = page.split("\n", -1);
        int count = parts.length;
        if (page.endsWith("\n")) {
            count--;
        }
        return count > 1;
    }

    private static String cause(Exception ex) {
        if (ex.getMessage() != null) {
            return ex.getMessage();
        }
        return ex.toString();
    }
}
