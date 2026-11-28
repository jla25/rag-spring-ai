package es.clavei.coworkrag.domain.model;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Estado de una cabecera y estado entre documentos del mismo código. */
public final class DocumentStatuses {

    private DocumentStatuses() {
    }

    /** Estado que se deduce solo de la cabecera. */
    public static DocumentStatus fromHeader(DocumentMetadata metadata, LocalDate today) {
        if (metadata.superseded()) {
            return DocumentStatus.OBSOLETE;
        }
        if (metadata.validTo() != null && metadata.validTo().isBefore(today)) {
            return DocumentStatus.OBSOLETE;
        }
        return DocumentStatus.CURRENT;
    }

    /**
     * Marca obsoleto todo documento cuyo código tiene otra versión más alta en el lote.
     * El orden de entrada se conserva. La lista devuelta no es modificable.
     */
    public static List<Document> resolveAcross(List<Document> documents) {
        Map<String, List<Integer>> newest = new HashMap<>();
        for (Document document : documents) {
            String code = document.metadata().code();
            if (code == null || code.isEmpty()) {
                continue;
            }
            List<Integer> key = versionKey(document.metadata().version());
            List<Integer> current = newest.get(code);
            if (current == null || compareKeys(key, current) > 0) {
                newest.put(code, key);
            }
        }
        List<Document> resolved = new ArrayList<>(documents.size());
        for (Document document : documents) {
            String code = document.metadata().code();
            if (code != null
                    && !code.isEmpty()
                    && compareKeys(versionKey(document.metadata().version()), newest.get(code)) < 0) {
                resolved.add(new Document(
                        document.docId(),
                        document.path(),
                        document.title(),
                        document.content(),
                        document.sha256(),
                        document.metadata(),
                        DocumentStatus.OBSOLETE));
            } else {
                resolved.add(document);
            }
        }
        return List.copyOf(resolved);
    }

    private static List<Integer> versionKey(String version) {
        if (version == null || version.isEmpty()) {
            return List.of(-1);
        }
        String[] parts = version.split("\\.", -1);
        List<Integer> key = new ArrayList<>(parts.length);
        for (String part : parts) {
            if (!part.isEmpty() && allDigits(part)) {
                key.add(Integer.parseInt(part));
            } else {
                key.add(-1);
            }
        }
        return List.copyOf(key);
    }

    private static boolean allDigits(String part) {
        for (int index = 0; index < part.length(); index++) {
            if (!Character.isDigit(part.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    private static int compareKeys(List<Integer> left, List<Integer> right) {
        int limit = Math.min(left.size(), right.size());
        for (int index = 0; index < limit; index++) {
            int comparison = Integer.compare(left.get(index), right.get(index));
            if (comparison != 0) {
                return comparison;
            }
        }
        return Integer.compare(left.size(), right.size());
    }
}
