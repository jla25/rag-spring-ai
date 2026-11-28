package es.clavei.coworkrag.application;

import es.clavei.coworkrag.api.RagMetrics;
import es.clavei.coworkrag.adapters.chunking.SectionChunker;
import es.clavei.coworkrag.adapters.embedding.ProfileEmbedder;
import es.clavei.coworkrag.adapters.fake.FakeChatModel;
import es.clavei.coworkrag.adapters.fake.FakeEmbeddingModel;
import es.clavei.coworkrag.adapters.loaders.MarkdownLoader;
import es.clavei.coworkrag.adapters.loaders.PdfLoader;
import es.clavei.coworkrag.adapters.privacy.NoopPrivacyGuard;
import es.clavei.coworkrag.adapters.privacy.RegexPrivacyGuard;
import es.clavei.coworkrag.domain.port.PrivacyGuard;
import es.clavei.coworkrag.adapters.prompts.FilePromptRepository;
import es.clavei.coworkrag.adapters.retrieval.VectorDocumentRetriever;
import es.clavei.coworkrag.adapters.store.JdbcChunkStore;
import es.clavei.coworkrag.domain.model.Answer;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.port.DocumentEmbedder;
import es.clavei.coworkrag.domain.port.PromptRepository;
import es.clavei.coworkrag.rag.advisor.RagChatClients;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import javax.sql.DataSource;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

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
class QueryPipelineTest {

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
    void prometheusScrapeContainsRagAsk() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        RagMetrics metrics = new RagMetrics(registry);
        metrics.ask(true, true);
        metrics.ingestDocuments(1);
        metrics.evalRun();
        String scrape = registry.scrape();
        assertThat(scrape).contains("rag_ask_total");
        assertThat(scrape).contains("rag_ingest_documents_total");
        assertThat(scrape).contains("rag_eval_runs_total");
    }

    @Test
    void answerCitesOnlyRetrievedCurrentChunks() {
        FakeChatModel llm = new FakeChatModel();
        RagQueryService query = queryService(llm, 0.0);
        Answer answer = query.ask("¿Cuántos días puedo trabajar desde el extranjero?");
        assertThat(answer.found()).isTrue();
        assertThat(answer.sources()).hasSize(1);
        assertThat(answer.sources().getFirst().status()).isEqualTo(DocumentStatus.CURRENT);
        assertThat(answer.sources().getFirst().docId()).isNotEqualTo("04-politica-trabajo-hibrido-2023.md");
        assertThat(llm.prompts().getFirst()).contains("[chunk_id: " + answer.sources().getFirst().chunkId() + "]");
        assertThat(llm.prompts().getFirst()).contains("Nubetec");
    }

    @Test
    void highThresholdNeverCallsTheLlm() {
        FakeChatModel llm = new FakeChatModel(List.of());
        Answer answer = queryService(llm, 0.99).ask("¿Cuál es el horario del comedor?");
        assertThat(answer.found()).isFalse();
        assertThat(answer.answer()).isEqualTo(RagQueryService.NOT_FOUND_ANSWER);
        assertThat(answer.sources()).isEmpty();
        assertThat(llm.callCount()).isZero();
    }

    @Test
    void questionWithRfcIsMaskedEndToEnd() {
        FakeChatModel llm = new FakeChatModel();
        Answer answer = queryService(llm, 0.0, new RegexPrivacyGuard(), true)
                .ask("Mi RFC es GODE561231GR8, ¿cuándo me pagan la nómina?");
        assertThat(answer.redactions()).containsExactly("RFC");
        assertThat(llm.prompts().getFirst()).doesNotContain("GODE561231GR8");
    }

    private static RagQueryService queryService(FakeChatModel llm, double threshold) {
        return queryService(llm, threshold, new NoopPrivacyGuard(), false);
    }

    private static RagQueryService queryService(
            FakeChatModel llm, double threshold, PrivacyGuard privacy, boolean logQuestion) {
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
        new IngestionService(
                List.of(new MarkdownLoader(TODAY), new PdfLoader(TODAY)),
                new SectionChunker(500, 50),
                embedder,
                store,
                Path.of("docs"))
                .run(false);
        VectorDocumentRetriever retriever = new VectorDocumentRetriever(embedder, store, false, 5);
        PromptRepository prompts = new FilePromptRepository(Path.of("prompts"));
        return new RagQueryService(
                RagChatClients.create(llm, privacy, logQuestion, retriever, retriever, prompts),
                prompts,
                new RagRuntimeSettings("v3", "vector", 5, threshold),
                1000);
    }
}
