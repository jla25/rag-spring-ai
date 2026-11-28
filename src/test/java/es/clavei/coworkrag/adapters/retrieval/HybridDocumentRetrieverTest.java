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

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import static es.clavei.coworkrag.adapters.retrieval.HybridDocumentRetriever.CANDIDATE_FACTOR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class HybridDocumentRetrieverTest {

    private static List<RrfCase> cases;

    @BeforeAll
    static void loadFixture() throws IOException {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .build();
        try (InputStream in = HybridDocumentRetrieverTest.class.getResourceAsStream("/parity/rrf-cases.json")) {
            if (in == null) {
                throw new IllegalStateException("missing /parity/rrf-cases.json");
            }
            cases = Arrays.asList(mapper.readValue(in.readAllBytes(), RrfCase[].class));
        }
    }

    @Test
    void rrfAddsTheContributionOfEachList() {
        List<RetrievedChunk> vector = List.of(chunk("a#0", 0.9, null), chunk("b#0", 0.8, null));
        List<RetrievedChunk> text = List.of(chunk("b#0", null, 1), chunk("c#0", null, 2));
        List<RetrievedChunk> fused = HybridDocumentRetriever.reciprocalRankFusion(vector, text, 60);
        assertThat(fused).extracting(result -> result.chunk().chunkId()).containsExactly("b#0", "a#0", "c#0");
        assertThat(fused.get(0).fusedScore()).isCloseTo(1.0 / 62 + 1.0 / 61, within(1e-12));
        assertThat(fused.get(1).fusedScore()).isCloseTo(1.0 / 61, within(1e-12));
        assertThat(fused.get(2).fusedScore()).isCloseTo(1.0 / 62, within(1e-12));
        assertThat(fused.get(0).vectorScore()).isEqualTo(0.8);
        assertThat(fused.get(0).textRank()).isEqualTo(1);
        assertThat(fused.get(1).vectorScore()).isEqualTo(0.9);
        assertThat(fused.get(1).textRank()).isNull();
        assertThat(fused.get(2).vectorScore()).isNull();
        assertThat(fused.get(2).textRank()).isEqualTo(2);
    }

    @Test
    void rrfTiesAreBrokenByChunkId() {
        List<RetrievedChunk> fused = HybridDocumentRetriever.reciprocalRankFusion(
                List.of(chunk("z#0", 0.9, null)), List.of(chunk("a#0", null, 1)), 60);
        assertThat(fused).extracting(result -> result.chunk().chunkId()).containsExactly("a#0", "z#0");
    }

    @Test
    void rrfWithOneEmptyListKeepsTheOtherOrder() {
        List<RetrievedChunk> fused = HybridDocumentRetriever.reciprocalRankFusion(
                List.of(chunk("a#0", 0.9, null), chunk("b#0", 0.5, null)), List.of(), 60);
        assertThat(fused).extracting(result -> result.chunk().chunkId()).containsExactly("a#0", "b#0");
    }

    @Test
    void fixtureMatchesPythonRrf() {
        assertThat(cases).isNotEmpty();
        for (RrfCase rrfCase : cases) {
            List<RetrievedChunk> fused = HybridDocumentRetriever.reciprocalRankFusion(
                    rrfCase.vector().stream().map(HybridDocumentRetrieverTest::fromItem).toList(),
                    rrfCase.text().stream().map(HybridDocumentRetrieverTest::fromItem).toList(),
                    rrfCase.rrfK());
            assertThat(fused).extracting(result -> result.chunk().chunkId())
                    .containsExactly(rrfCase.fused().stream().map(RankItem::chunkId).toArray(String[]::new));
            for (int index = 0; index < rrfCase.fused().size(); index++) {
                RankItem expected = rrfCase.fused().get(index);
                RetrievedChunk actual = fused.get(index);
                assertThat(actual.vectorScore()).isEqualTo(expected.vectorScore());
                assertThat(actual.textRank()).isEqualTo(expected.textRank());
                assertThat(actual.fusedScore()).isCloseTo(expected.fusedScore(), within(1e-12));
            }
        }
    }

    @Test
    void searchesBothAndCutsToTopK() {
        RecordingStore store = new RecordingStore();
        HybridDocumentRetriever retriever =
                new HybridDocumentRetriever(embedder(16), store, false, 60, 5);
        List<RetrievedChunk> results = retriever.retrieve("¿Qué es un SEV3?", 2);
        assertThat(store.calls).containsExactly(
                new Call("vector", 16, 2 * CANDIDATE_FACTOR, false),
                new Call("text", "¿Qué es un SEV3?", 2 * CANDIDATE_FACTOR, false));
        assertThat(results).extracting(result -> result.chunk().chunkId()).containsExactly("c#0", "a#0");
    }

    @Test
    void passesIncludeObsolete() {
        RecordingStore store = new RecordingStore();
        new HybridDocumentRetriever(embedder(8), store, true, 60, 1).retrieve("q", 1);
        assertThat(store.calls).extracting(Call::includeObsolete).containsExactly(true, true);
    }

    private static DocumentEmbedder embedder(int dimension) {
        return new ProfileEmbedder(new FakeEmbeddingModel(dimension), dimension);
    }

    private static RetrievedChunk fromItem(RankItem item) {
        return chunk(item.chunkId(), item.vectorScore(), item.textRank());
    }

    private static RetrievedChunk chunk(String chunkId, Double vectorScore, Integer textRank) {
        Chunk c = new Chunk(chunkId, chunkId.split("#")[0], 0, "D > S", null, "t");
        return new RetrievedChunk(c, "D", DocumentStatus.CURRENT, vectorScore, textRank, 0.0);
    }

    private record RankItem(String chunkId, Double vectorScore, Integer textRank, Double fusedScore) {
    }

    private record RrfCase(String name, int rrfK, List<RankItem> vector, List<RankItem> text, List<RankItem> fused) {
    }

    private record Call(String kind, Object queryOrDims, int topK, boolean includeObsolete) {
    }

    private static final class RecordingStore implements ChunkStore {
        private final List<Call> calls = new ArrayList<>();

        @Override
        public List<RetrievedChunk> searchVector(float[] embedding, int topK, boolean includeObsolete) {
            calls.add(new Call("vector", embedding.length, topK, includeObsolete));
            return List.of(chunk("a#0", 0.9, null), chunk("b#0", 0.7, null), chunk("c#0", 0.6, null));
        }

        @Override
        public List<RetrievedChunk> searchText(String query, int topK, boolean includeObsolete) {
            calls.add(new Call("text", query, topK, includeObsolete));
            return List.of(chunk("c#0", null, 1), chunk("d#0", null, 2));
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
