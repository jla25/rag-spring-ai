package es.clavei.coworkrag.adapters.retrieval;

import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.ChunkRetriever;
import es.clavei.coworkrag.domain.port.ChunkStore;
import es.clavei.coworkrag.domain.port.DocumentEmbedder;

import java.util.ArrayList;
import java.util.List;

import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;

/** Recuperador vectorial: embebe la pregunta y pide los vecinos al almacén. */
public final class VectorDocumentRetriever implements ChunkRetriever, DocumentRetriever {

    private final DocumentEmbedder embedder;
    private final ChunkStore store;
    private final boolean includeObsolete;
    private final int defaultTopK;

    public VectorDocumentRetriever(
            DocumentEmbedder embedder, ChunkStore store, boolean includeObsolete, int defaultTopK) {
        this.embedder = embedder;
        this.store = store;
        this.includeObsolete = includeObsolete;
        this.defaultTopK = defaultTopK;
    }

    @Override
    public List<RetrievedChunk> retrieve(String question, int topK) {
        float[] embedding = embedder.embedQuery(question);
        List<RetrievedChunk> results = store.searchVector(embedding, topK, includeObsolete);
        List<RetrievedChunk> ranked = new ArrayList<>(results.size());
        for (RetrievedChunk result : results) {
            double fused = result.vectorScore() == null ? 0.0 : result.vectorScore();
            ranked.add(new RetrievedChunk(
                    result.chunk(),
                    result.docTitle(),
                    result.docStatus(),
                    result.vectorScore(),
                    result.textRank(),
                    fused));
        }
        return List.copyOf(ranked);
    }

    @Override
    public List<Document> retrieve(Query query) {
        return RetrieverSupport.toDocuments(retrieve(query.text(), RetrieverSupport.topK(query, defaultTopK)));
    }
}
