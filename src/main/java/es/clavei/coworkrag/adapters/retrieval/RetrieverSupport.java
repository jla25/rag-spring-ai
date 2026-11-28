package es.clavei.coworkrag.adapters.retrieval;

import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;

/** Traduce {@link Query} y {@link RetrievedChunk} al {@link Document} de Spring AI. */
final class RetrieverSupport {

    private RetrieverSupport() {
    }

    static int topK(Query query, int defaultTopK) {
        Object value = query.context() == null ? null : query.context().get("topK");
        if (value instanceof Number number) {
            return number.intValue();
        }
        return defaultTopK;
    }

    static List<Document> toDocuments(List<RetrievedChunk> chunks) {
        List<Document> documents = new ArrayList<>(chunks.size());
        for (RetrievedChunk result : chunks) {
            documents.add(toDocument(result));
        }
        return List.copyOf(documents);
    }

    private static Document toDocument(RetrievedChunk result) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("doc_id", result.chunk().docId());
        metadata.put("doc_title", result.docTitle());
        metadata.put("section_path", result.chunk().sectionPath());
        if (result.chunk().page() != null) {
            metadata.put("page", result.chunk().page());
        }
        metadata.put("doc_status", result.docStatus().name().toLowerCase(Locale.ROOT));
        if (result.vectorScore() != null) {
            metadata.put("vector_score", result.vectorScore());
        }
        if (result.textRank() != null) {
            metadata.put("text_rank", result.textRank());
        }
        metadata.put("fused_score", result.fusedScore());
        return Document.builder()
                .id(result.chunk().chunkId())
                .text(result.chunk().text())
                .metadata(metadata)
                .score(result.fusedScore())
                .build();
    }
}
