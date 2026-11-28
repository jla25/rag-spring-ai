package es.clavei.coworkrag.application;

import es.clavei.coworkrag.adapters.chunking.SectionChunker;
import es.clavei.coworkrag.adapters.embedding.ProfileEmbedder;
import es.clavei.coworkrag.adapters.fake.FakeEmbeddingModel;
import es.clavei.coworkrag.adapters.loaders.MarkdownLoader;
import es.clavei.coworkrag.adapters.loaders.PdfLoader;
import es.clavei.coworkrag.adapters.retrieval.HybridDocumentRetriever;
import es.clavei.coworkrag.adapters.retrieval.VectorDocumentRetriever;
import es.clavei.coworkrag.adapters.store.JdbcChunkStore;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.DocumentEmbedder;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class RetrievalPipelineTest {

    static {
        System.setProperty("ryuk.disabled", "true");
    }

    private static final int DIMENSION = 8;
    private static final LocalDate TODAY = LocalDate.of(2026, 1, 1);
    private static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse("pgvector/pgvector:pg17")
            .asCompatibleSubstituteFor("postgres");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(POSTGRES_IMAGE)
            .withDatabaseName("rag")
            .withUsername("rag")
            .withPassword("rag");

    @Test
    void vectorAndHybridRetrievalOverTheCorpus() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(POSTGRES.getJdbcUrl());
        config.setUsername(POSTGRES.getUsername());
        config.setPassword(POSTGRES.getPassword());
        DataSource dataSource = new HikariDataSource(config);
        Flyway.configure().dataSource(dataSource).load().migrate();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        TransactionTemplate transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        JdbcChunkStore store = new JdbcChunkStore(
                jdbc, transactions, "fake:bag-of-words:8", "fake", "bag-of-words", DIMENSION);
        DocumentEmbedder embedder = new ProfileEmbedder(new FakeEmbeddingModel(DIMENSION), DIMENSION);
        IngestionService ingestion = new IngestionService(
                List.of(new MarkdownLoader(TODAY), new PdfLoader(TODAY)),
                new SectionChunker(500, 50),
                embedder,
                store,
                Path.of("docs"));
        ingestion.run(false);

        List<RetrievedChunk> currentOnly =
                new VectorDocumentRetriever(embedder, store, false, 67).retrieve("trabajo remoto", 67);
        List<RetrievedChunk> withObsolete =
                new VectorDocumentRetriever(embedder, store, true, 67).retrieve("trabajo remoto", 67);

        assertThat(currentOnly).hasSize(67 - 4);
        assertThat(withObsolete).hasSize(67);
        assertThat(currentOnly).allMatch(result -> result.vectorScore() != null);
        List<Double> scores = currentOnly.stream().map(RetrievedChunk::vectorScore).toList();
        assertThat(scores).isSortedAccordingTo((a, b) -> Double.compare(b, a));

        List<RetrievedChunk> hybrid = new HybridDocumentRetriever(embedder, store, false, 60, 5)
                .retrieve("¿De qué trata la RH-POL-007?", 5);
        assertThat(hybrid).hasSize(5);
        assertThat(hybrid).allMatch(result -> result.docStatus().name().equals("CURRENT"));
        assertThat(hybrid).anyMatch(result -> result.textRank() != null);
        List<Double> fused = hybrid.stream().map(RetrievedChunk::fusedScore).toList();
        assertThat(fused).isSortedAccordingTo((a, b) -> Double.compare(b, a));
        assertThat(hybrid)
                .anyMatch(result -> result.chunk().docId().startsWith("08-") && result.textRank() != null);
    }
}
