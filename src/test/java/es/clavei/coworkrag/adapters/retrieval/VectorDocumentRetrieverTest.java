package es.clavei.coworkrag.adapters.retrieval;

import es.clavei.coworkrag.adapters.embedding.ProfileEmbedder;
import es.clavei.coworkrag.adapters.fake.FakeEmbeddingModel;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.IndexedDocument;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.ChunkStore;
import es.clavei.coworkrag.domain.port.DocumentEmbedder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class VectorDocumentRetrieverTest {

    @Test
    void embedsTheQuestionAndSearches() {
        RecordingStore store = new RecordingStore(List.of(retrieved("a.md#0", 0.9), retrieved("b.md#0", 0.4)));
        VectorDocumentRetriever retriever = new VectorDocumentRetriever(embedder(16), store, false, 5);
        List<RetrievedChunk> results = retriever.retrieve("¿cuántas semanas?", 2);
        assertThat(store.calls).containsExactly(new Call(16, 2, false));
        assertThat(results).extracting(result -> result.chunk().chunkId()).containsExactly("a.md#0", "b.md#0");
        assertThat(retriever).isInstanceOf(DocumentRetriever.class);
        assertThat(retriever.retrieve(new Query("¿cuántas semanas?"))).extracting(org.springframework.ai.document.Document::getId)
                .containsExactly("a.md#0", "b.md#0");
    }

    @Test
    void exposesSimilarityAsFusedScore() {
        RecordingStore store = new RecordingStore(List.of(retrieved("a.md#0", 0.83)));
        List<RetrievedChunk> results =
                new VectorDocumentRetriever(embedder(16), store, true, 1).retrieve("x", 1);
        assertThat(results.get(0).fusedScore()).isCloseTo(0.83, within(1e-9));
        assertThat(store.calls.get(0).includeObsolete()).isTrue();
    }

    private static DocumentEmbedder embedder(int dimension) {
        return new ProfileEmbedder(new FakeEmbeddingModel(dimension), dimension);
    }

    private static RetrievedChunk retrieved(String chunkId, Double score) {
        Chunk chunk = new Chunk(chunkId, chunkId.split("#")[0], 0, "Doc > S", null, "t");
        return new RetrievedChunk(chunk, "Doc", DocumentStatus.CURRENT, score, null, 0.0);
    }

    private record Call(int dims, int topK, boolean includeObsolete) {
    }

    private static final class RecordingStore implements ChunkStore {
        private final List<RetrievedChunk> results;
        private final List<Call> calls = new ArrayList<>();

        private RecordingStore(List<RetrievedChunk> results) {
            this.results = results;
        }

        @Override
        public List<RetrievedChunk> searchVector(float[] embedding, int topK, boolean includeObsolete) {
            calls.add(new Call(embedding.length, topK, includeObsolete));
            return results.subList(0, Math.min(topK, results.size()));
        }

        @Override
        public Map<String, String> getDocumentHashes() {
            return Map.of();
        }

        @Override
        public int upsertDocument(Document document, List<Chunk> chunks, List<float[]> embeddings) {
            return 0;
        }

        @Override
        public void setStatus(String docId, DocumentStatus status) {
        }

        @Override
        public void deleteDocument(String docId) {
        }

        @Override
        public List<RetrievedChunk> searchText(String query, int topK, boolean includeObsolete) {
            return List.of();
        }

        @Override
        public List<IndexedDocument> listDocuments() {
            return List.of();
        }

        @Override
        public List<Chunk> chunksMissingEmbeddings(String docId) {
            return List.of();
        }

        @Override
        public int saveEmbeddings(List<Chunk> chunks, List<float[]> embeddings) {
            return 0;
        }
    }
}
