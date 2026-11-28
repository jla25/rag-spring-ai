package es.clavei.coworkrag.adapters.loaders;

import es.clavei.coworkrag.domain.error.DocumentLoadException;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.model.DocumentMetadata;
import es.clavei.coworkrag.domain.model.DocumentStatuses;

import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;

/** Arma un {@link Document} a partir del texto ya normalizado. */
public final class DocumentAssembly {

    private DocumentAssembly() {
    }

    public static Document build(Path path, byte[] raw, String normalized, LocalDate today) {
        String name = path.getFileName().toString();
        if (normalized.strip().isEmpty()) {
            throw new DocumentLoadException(name + ": no extractable text");
        }
        HeaderParser.HeaderSplit split = HeaderParser.split(normalized);
        DocumentMetadata metadata = split.metadata();
        String content = split.remaining();
        return new Document(
                name,
                path.toString().replace('\\', '/'),
                extractTitle(content, stem(name)),
                content,
                sha256(raw),
                metadata,
                DocumentStatuses.fromHeader(metadata, today));
    }

    private static String extractTitle(String content, String fallback) {
        for (String line : content.split("\n", -1)) {
            if (line.startsWith("# ")) {
                return line.substring(2).strip();
            }
        }
        return fallback;
    }

    private static String stem(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot > 0) {
            return fileName.substring(0, dot);
        }
        return fileName;
    }

    private static String sha256(byte[] raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw);
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
