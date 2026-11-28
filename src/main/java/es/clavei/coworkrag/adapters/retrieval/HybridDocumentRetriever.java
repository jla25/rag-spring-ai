package es.clavei.coworkrag.adapters.retrieval;

import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.ChunkRetriever;
import es.clavei.coworkrag.domain.port.ChunkStore;
import es.clavei.coworkrag.domain.port.DocumentEmbedder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;

/**
 * Recuperador híbrido: vector + texto completo, fusionados con RRF.
 * {@code fused_score = sum 1 / (rrfK + rank)} sobre las listas donde aparece el fragmento.
 */
public final class HybridDocumentRetriever implements ChunkRetriever, DocumentRetriever {

    public static final int CANDIDATE_FACTOR = 4;

    private final DocumentEmbedder embedder;
    private final ChunkStore store;
    private final boolean includeObsolete;
    private final int rrfK;
    private final int defaultTopK;

    public HybridDocumentRetriever(
            DocumentEmbedder embedder,
            ChunkStore store,
            boolean includeObsolete,
            int rrfK,
            int defaultTopK) {
        this.embedder = embedder;
        this.store = store;
        this.includeObsolete = includeObsolete;
        this.rrfK = rrfK;
        this.defaultTopK = defaultTopK;
    }

    @Override
    public List<RetrievedChunk> retrieve(String question, int topK) {
        int candidates = topK * CANDIDATE_FACTOR;
        float[] embedding = embedder.embedQuery(question);
        List<RetrievedChunk> vector = store.searchVector(embedding, candidates, includeObsolete);
        List<RetrievedChunk> text = store.searchText(question, candidates, includeObsolete);
        List<RetrievedChunk> fused = reciprocalRankFusion(vector, text, rrfK);
        if (fused.size() > topK) {
            return List.copyOf(fused.subList(0, topK));
        }
        return fused;
    }

    @Override
    public List<Document> retrieve(Query query) {
        return RetrieverSupport.toDocuments(retrieve(query.text(), RetrieverSupport.topK(query, defaultTopK)));
    }

    public static List<RetrievedChunk> reciprocalRankFusion(
            List<RetrievedChunk> vectorResults, List<RetrievedChunk> textResults, int rrfK) {
        Map<String, RetrievedChunk> merged = new LinkedHashMap<>();
        for (int index = 0; index < vectorResults.size(); index++) {
            RetrievedChunk result = vectorResults.get(index);
            double contribution = 1.0 / (rrfK + index + 1);
            merged.put(
                    result.chunk().chunkId(),
                    new RetrievedChunk(
                            result.chunk(),
                            result.docTitle(),
                            result.docStatus(),
                            result.vectorScore(),
                            result.textRank(),
                            contribution));
        }
        for (int index = 0; index < textResults.size(); index++) {
            RetrievedChunk result = textResults.get(index);
            String chunkId = result.chunk().chunkId();
            double contribution = 1.0 / (rrfK + index + 1);
            int rank = index + 1;
            RetrievedChunk current = merged.get(chunkId);
            if (current == null) {
                merged.put(
                        chunkId,
                        new RetrievedChunk(
                                result.chunk(),
                                result.docTitle(),
                                result.docStatus(),
                                result.vectorScore(),
                                rank,
                                contribution));
            } else {
                merged.put(
                        chunkId,
                        new RetrievedChunk(
                                current.chunk(),
                                current.docTitle(),
                                current.docStatus(),
                                current.vectorScore(),
                                rank,
                                current.fusedScore() + contribution));
            }
        }
        List<RetrievedChunk> fused = new ArrayList<>(merged.values());
        fused.sort(Comparator.comparing(RetrievedChunk::fusedScore)
                .reversed()
                .thenComparing(result -> result.chunk().chunkId()));
        return List.copyOf(fused);
    }
}
