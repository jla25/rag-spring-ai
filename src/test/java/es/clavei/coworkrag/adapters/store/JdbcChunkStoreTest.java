package es.clavei.coworkrag.adapters.store;

import es.clavei.coworkrag.domain.error.ConfigurationException;
import es.clavei.coworkrag.domain.error.ProviderException;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.model.DocumentMetadata;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.IndexedDocument;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.ChunkStore;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

@Testcontainers
class JdbcChunkStoreTest {

    static {
        // Docker Desktop: el servicio test habla con el daemon por el socket, no con Ryuk en 172.17.0.1.
        System.setProperty("ryuk.disabled", "true");
    }

    private static final int DIMENSION = 8;
    private static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse("pgvector/pgvector:pg17")
            .asCompatibleSubstituteFor("postgres");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(POSTGRES_IMAGE)
            .withDatabaseName("rag")
            .withUsername("rag")
            .withPassword("rag");

    private static JdbcClient jdbc;
    private static TransactionTemplate transactions;
    private static JdbcChunkStore store;

    @BeforeAll
    static void startSchema() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(POSTGRES.getJdbcUrl());
        config.setUsername(POSTGRES.getUsername());
        config.setPassword(POSTGRES.getPassword());
        DataSource dataSource = new HikariDataSource(config);
        Flyway.configure().dataSource(dataSource).load().migrate();
        jdbc = JdbcClient.create(dataSource);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        store = storeFor("test:fake:8");
    }

    @BeforeEach
    void emptyTables() {
        jdbc.sql("TRUNCATE chunk_embeddings, chunks, documents, embedding_profiles CASCADE").update();
    }

    @Test
    void storeSatisfiesThePort() {
        assertThat(store).isInstanceOf(ChunkStore.class);
    }

    @Test
    void migrateIsIdempotent() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .load()
                .migrate();
        assertThat(store.getDocumentHashes()).isEmpty();
    }

    @Test
    void dimensionChangeRequiresReindex() {
        store.upsertDocument(makeDocument("a.md"), List.of(makeChunk("a.md", 0, "uno")), List.of(axis(0)));
        JdbcChunkStore otherDimension = new JdbcChunkStore(jdbc, transactions, "test:fake:8", "test", "fake", 16);
        assertThatThrownBy(() -> otherDimension.upsertDocument(
                        makeDocument("b.md"), List.of(makeChunk("b.md", 0, "dos")), List.of(axis(16, 0))))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("Re-index");
    }

    @Test
    void upsertRegistersHashAndChunks() {
        List<Chunk> chunks = List.of(makeChunk("a.md", 0, "uno"), makeChunk("a.md", 1, "dos"));
        int written = store.upsertDocument(makeDocument("a.md"), chunks, List.of(axis(0), axis(1)));
        assertThat(written).isEqualTo(2);
        assertThat(store.getDocumentHashes()).containsEntry("a.md", "h1");
    }

    @Test
    void upsertReplacesPreviousChunks() {
        List<Chunk> old = new ArrayList<>();
        List<float[]> oldVectors = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            old.add(makeChunk("a.md", index, "texto antiguo hospedaje " + index));
            oldVectors.add(axis(index));
        }
        store.upsertDocument(makeDocument("a.md"), old, oldVectors);
        store.upsertDocument(
                makeDocument("a.md", "h2", DocumentStatus.CURRENT),
                List.of(makeChunk("a.md", 0, "texto nuevo")),
                List.of(axis(0)));
        assertThat(store.getDocumentHashes()).containsEntry("a.md", "h2");
        assertThat(store.searchText("hospedaje", 5, true)).isEmpty();
        assertThat(store.searchVector(axis(0), 10, true)).hasSize(1);
    }

    @Test
    void deleteDocumentRemovesItsChunks() {
        store.upsertDocument(makeDocument("a.md"), List.of(makeChunk("a.md", 0, "uno")), List.of(axis(0)));
        store.deleteDocument("a.md");
        assertThat(store.getDocumentHashes()).isEmpty();
        assertThat(store.searchVector(axis(0), 5, true)).isEmpty();
    }

    @Test
    void metadataIsStored() {
        store.upsertDocument(makeDocument("a.md"), List.of(makeChunk("a.md", 0, "uno")), List.of(axis(0)));
        var row = jdbc.sql("SELECT code, version, owner, valid_from, status FROM documents")
                .query((rs, rowNum) -> List.of(
                        rs.getString("code"),
                        rs.getString("version"),
                        rs.getString("owner"),
                        rs.getObject("valid_from", LocalDate.class),
                        rs.getString("status")))
                .single();
        assertThat(row).containsExactly("RH-POL-001", "1.0", "Recursos Humanos", LocalDate.of(2025, 1, 1), "current");
    }

    @Test
    void searchVectorOrdersByCosineSimilarity() {
        List<Chunk> chunks = List.of(makeChunk("a.md", 0, "uno"), makeChunk("a.md", 1, "dos"));
        store.upsertDocument(makeDocument("a.md"), chunks, List.of(axis(0), axis(1)));
        List<RetrievedChunk> results = store.searchVector(axis(1), 2, false);
        assertThat(results).extracting(r -> r.chunk().chunkId()).containsExactly("a.md#1", "a.md#0");
        assertThat(results.get(0).vectorScore()).isCloseTo(1.0, within(1e-6));
        assertThat(results.get(0).docTitle()).isEqualTo("Título a.md");
    }

    @Test
    void searchTextMatchesSpanishWordForms() {
        String text = "Las vacaciones se solicitan en el portal Gente con 15 días de anticipación.";
        store.upsertDocument(makeDocument("a.md"), List.of(makeChunk("a.md", 0, text)), List.of(axis(0)));
        List<RetrievedChunk> results = store.searchText("¿Cómo solicito mis vacaciones?", 5, false);
        assertThat(results).extracting(r -> r.chunk().chunkId()).containsExactly("a.md#0");
        assertThat(results.get(0).textRank()).isEqualTo(1);
    }

    @Test
    void searchTextDoesNotStemTwice() {
        List<Chunk> chunks = List.of(
                makeChunk("a.md", 0, "Paternidad: 4 semanas"),
                makeChunk("a.md", 1, "¿Cuánto es el aguinaldo?"));
        store.upsertDocument(makeDocument("a.md"), chunks, List.of(axis(0), axis(1)));
        List<RetrievedChunk> results = store.searchText("¿Cuántas semanas de paternidad me dan?", 5, false);
        assertThat(results.get(0).chunk().chunkId()).isEqualTo("a.md#0");
    }

    @Test
    void questionWithOnlyStopWordsMatchesNothing() {
        store.upsertDocument(makeDocument("a.md"), List.of(makeChunk("a.md", 0, "de la que el")), List.of(axis(0)));
        assertThat(store.searchText("¿de la que?", 5, false)).isEmpty();
    }

    @Test
    void searchTextReturnsNothingForUnrelatedWords() {
        store.upsertDocument(makeDocument("a.md"), List.of(makeChunk("a.md", 0, "vacaciones")), List.of(axis(0)));
        assertThat(store.searchText("hospedaje internacional", 5, false)).isEmpty();
    }

    @Test
    void obsoleteDocumentsAreExcludedUnlessRequested() {
        store.upsertDocument(makeDocument("new.md"), List.of(makeChunk("new.md", 0, "remoto")), List.of(axis(0)));
        store.upsertDocument(
                makeDocument("old.md", "h1", DocumentStatus.OBSOLETE),
                List.of(makeChunk("old.md", 0, "remoto")),
                List.of(axis(0)));
        List<RetrievedChunk> currentOnly = store.searchVector(axis(0), 5, false);
        List<RetrievedChunk> everything = store.searchText("remoto", 5, true);
        assertThat(currentOnly).extracting(r -> r.chunk().docId()).containsExactly("new.md");
        assertThat(everything.stream().map(r -> r.chunk().docId()).collect(Collectors.toSet()))
                .isEqualTo(Set.of("new.md", "old.md"));
        assertThat(everything.stream().map(RetrievedChunk::docStatus).collect(Collectors.toSet()))
                .isEqualTo(Set.of(DocumentStatus.CURRENT, DocumentStatus.OBSOLETE));
    }

    @Test
    void setStatusMarksADocumentObsolete() {
        store.upsertDocument(makeDocument("a.md"), List.of(makeChunk("a.md", 0, "uno")), List.of(axis(0)));
        store.setStatus("a.md", DocumentStatus.OBSOLETE);
        assertThat(store.searchVector(axis(0), 5, false)).isEmpty();
    }

    @Test
    void mismatchedEmbeddingsAreRejected() {
        Document document = makeDocument("a.md");
        Chunk chunk = makeChunk("a.md", 0, "uno");
        assertThatThrownBy(() -> store.upsertDocument(document, List.of(chunk), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.upsertDocument(document, List.of(chunk), List.of(new float[] {1.0f, 0.0f})))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(store.getDocumentHashes()).isEmpty();
    }

    @Test
    void unreachableDatabaseRaisesProviderException() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setUrl("jdbc:postgresql://127.0.0.1:1/rag?connectTimeout=2");
        dataSource.setUsername("rag");
        dataSource.setPassword("rag");
        JdbcChunkStore unreachable = new JdbcChunkStore(
                JdbcClient.create(dataSource),
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)),
                "test:fake:8",
                "test",
                "fake",
                DIMENSION);
        assertThatThrownBy(unreachable::getDocumentHashes)
                .isInstanceOf(ProviderException.class)
                .hasMessageContaining("Database unavailable");
    }

    @Test
    void otherProfileDoesNotSeeEmbeddings() {
        store.upsertDocument(makeDocument("a.md"), List.of(makeChunk("a.md", 0, "uno")), List.of(axis(0)));
        JdbcChunkStore other = storeFor("test:other:8");
        assertThat(other.searchVector(axis(0), 5, true)).isEmpty();
        assertThat(store.searchVector(axis(0), 5, true)).isNotEmpty();
    }

    @Test
    void deleteDocumentClearsEmbeddings() {
        store.upsertDocument(makeDocument("a.md"), List.of(makeChunk("a.md", 0, "uno")), List.of(axis(0)));
        store.deleteDocument("a.md");
        int remaining = jdbc.sql("SELECT COUNT(*) FROM chunk_embeddings").query(Integer.class).single();
        assertThat(remaining).isZero();
    }

    @Test
    void listDocumentsOrdersByDocIdAndOmitsContent() {
        store.upsertDocument(makeDocument("b.md"), List.of(makeChunk("b.md", 0, "uno")), List.of(axis(0)));
        store.upsertDocument(makeDocument("a.md"), List.of(makeChunk("a.md", 0, "dos")), List.of(axis(1)));
        List<IndexedDocument> listed = store.listDocuments();
        assertThat(listed).extracting(IndexedDocument::docId).containsExactly("a.md", "b.md");
        assertThat(listed.get(0).title()).isEqualTo("Título a.md");
        assertThat(listed.get(0).sha256()).isEqualTo("h1");
        assertThat(listed.get(0).path()).isEqualTo("/app/docs/a.md");
        assertThat(listed.get(0).status()).isEqualTo(DocumentStatus.CURRENT);
        assertThat(listed.get(0).metadata().code()).isEqualTo("RH-POL-001");
        assertThat(listed.get(0).metadata().owner()).isEqualTo("Recursos Humanos");
    }

    @Test
    void chunksMissingEmbeddingsAreThoseWithoutThisProfile() {
        List<Chunk> chunks = List.of(makeChunk("a.md", 0, "uno"), makeChunk("a.md", 1, "dos"));
        store.upsertDocument(makeDocument("a.md"), chunks, List.of(axis(0), axis(1)));
        assertThat(store.chunksMissingEmbeddings("a.md")).isEmpty();
        JdbcChunkStore other = storeFor("test:other:8");
        assertThat(other.chunksMissingEmbeddings("a.md"))
                .extracting(Chunk::chunkId)
                .containsExactly("a.md#0", "a.md#1");
    }

    @Test
    void saveEmbeddingsWritesOnlyTheMissingVectors() {
        List<Chunk> chunks = List.of(makeChunk("a.md", 0, "uno"), makeChunk("a.md", 1, "dos"));
        store.upsertDocument(makeDocument("a.md"), chunks, List.of(axis(0), axis(1)));
        jdbc.sql("DELETE FROM chunk_embeddings WHERE chunk_id = ? AND profile_id = ?")
                .param("a.md#1")
                .param("test:fake:8")
                .update();
        assertThat(store.chunksMissingEmbeddings("a.md")).extracting(Chunk::chunkId).containsExactly("a.md#1");
        int written = store.saveEmbeddings(List.of(makeChunk("a.md", 1, "dos")), List.of(axis(1)));
        assertThat(written).isEqualTo(1);
        assertThat(store.chunksMissingEmbeddings("a.md")).isEmpty();
        assertThat(store.searchVector(axis(1), 5, true))
                .extracting(result -> result.chunk().chunkId())
                .contains("a.md#1");
    }

    @Test
    void saveEmbeddingsRejectsMismatchedSizes() {
        Chunk chunk = makeChunk("a.md", 0, "uno");
        store.upsertDocument(makeDocument("a.md"), List.of(chunk), List.of(axis(0)));
        assertThatThrownBy(() -> store.saveEmbeddings(List.of(chunk), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.saveEmbeddings(List.of(chunk), List.of(new float[] {1.0f})))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static JdbcChunkStore storeFor(String profileId) {
        return new JdbcChunkStore(jdbc, transactions, profileId, "test", "fake", DIMENSION);
    }

    private static Document makeDocument(String docId) {
        return makeDocument(docId, "h1", DocumentStatus.CURRENT);
    }

    private static Document makeDocument(String docId, String sha256, DocumentStatus status) {
        return new Document(
                docId,
                "/app/docs/" + docId,
                "Título " + docId,
                "",
                sha256,
                new DocumentMetadata(
                        "RH-POL-001",
                        "1.0",
                        LocalDate.of(2025, 1, 1),
                        null,
                        null,
                        "Recursos Humanos",
                        null,
                        false),
                status);
    }

    private static Chunk makeChunk(String docId, int index, String text) {
        return new Chunk(
                docId + "#" + index,
                docId,
                index,
                "Título " + docId + " > Sección " + index,
                null,
                text);
    }

    private static float[] axis(int position) {
        return axis(DIMENSION, position);
    }

    private static float[] axis(int dimension, int position) {
        float[] vector = new float[dimension];
        vector[position] = 1.0f;
        return vector;
    }
}
