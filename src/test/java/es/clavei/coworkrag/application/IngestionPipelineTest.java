package es.clavei.coworkrag.application;

import es.clavei.coworkrag.adapters.chunking.SectionChunker;
import es.clavei.coworkrag.adapters.embedding.ProfileEmbedder;
import es.clavei.coworkrag.adapters.fake.FakeEmbeddingModel;
import es.clavei.coworkrag.adapters.loaders.MarkdownLoader;
import es.clavei.coworkrag.adapters.loaders.PdfLoader;
import es.clavei.coworkrag.adapters.store.JdbcChunkStore;
import es.clavei.coworkrag.domain.model.IngestionReport;
import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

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
class IngestionPipelineTest {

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
    void ingestCorpusIntoPostgresTwice() {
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
        IngestionService service = new IngestionService(
                List.of(new MarkdownLoader(TODAY), new PdfLoader(TODAY)),
                new SectionChunker(500, 50),
                new ProfileEmbedder(new FakeEmbeddingModel(DIMENSION), DIMENSION),
                store,
                Path.of("docs"));

        IngestionReport first = service.run(false);
        IngestionReport second = service.run(false);

        assertThat(first.created()).isEqualTo(13);
        assertThat(first.chunksWritten()).isEqualTo(67);
        assertThat(first.failed()).isEmpty();
        assertThat(second.created()).isZero();
        assertThat(second.updated()).isZero();
        assertThat(second.unchanged()).isEqualTo(13);
        assertThat(second.chunksWritten()).isZero();

        List<RetrievedChunk> paternity = store.searchText("¿Cuántas semanas de paternidad me dan?", 3, false);
        assertThat(paternity.get(0).chunk().docId()).isEqualTo("12-politica-licencias-y-permisos.pdf");

        Set<String> remote = store.searchText("trabajo remoto desde el extranjero", 20, false).stream()
                .map(hit -> hit.chunk().docId())
                .collect(Collectors.toSet());
        assertThat(remote).doesNotContain("04-politica-trabajo-hibrido-2023.md");
    }
}
