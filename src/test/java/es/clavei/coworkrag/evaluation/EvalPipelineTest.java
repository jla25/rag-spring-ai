package es.clavei.coworkrag.evaluation;

import es.clavei.coworkrag.adapters.chunking.SectionChunker;
import es.clavei.coworkrag.adapters.embedding.ProfileEmbedder;
import es.clavei.coworkrag.adapters.fake.FakeChatModel;
import es.clavei.coworkrag.adapters.fake.FakeEmbeddingModel;
import es.clavei.coworkrag.adapters.loaders.MarkdownLoader;
import es.clavei.coworkrag.adapters.loaders.PdfLoader;
import es.clavei.coworkrag.adapters.privacy.RegexPrivacyGuard;
import es.clavei.coworkrag.adapters.prompts.FilePromptRepository;
import es.clavei.coworkrag.adapters.retrieval.VectorDocumentRetriever;
import es.clavei.coworkrag.adapters.store.JdbcChunkStore;
import es.clavei.coworkrag.application.IngestionService;
import es.clavei.coworkrag.application.RagQueryService;
import es.clavei.coworkrag.application.RagRuntimeSettings;
import es.clavei.coworkrag.domain.port.DocumentEmbedder;
import es.clavei.coworkrag.domain.port.PrivacyGuard;
import es.clavei.coworkrag.domain.port.PromptRepository;
import es.clavei.coworkrag.rag.advisor.RagChatClients;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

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
class EvalPipelineTest {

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
    void fullEvaluationRunsOverTheCorpus() {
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
        PrivacyGuard privacy = new RegexPrivacyGuard();
        PromptRepository prompts = new FilePromptRepository(Path.of("prompts"));
        FakeChatModel llm = new FakeChatModel();
        RagQueryService query = new RagQueryService(
                RagChatClients.create(llm, privacy, false, retriever, retriever, prompts),
                prompts,
                new RagRuntimeSettings("v3", "vector", 5, 0.0),
                1000);
        Map<String, Object> report = new EvalRunner(privacy, retriever, query, 5)
                .run(EvalDatasets.loadQuestions(Path.of("eval/datasets/main.json")), 1);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> questions = (List<Map<String, Object>>) report.get("questions");
        assertThat(questions).hasSize(15);
        @SuppressWarnings("unchecked")
        Map<String, Object> summary = (Map<String, Object>) report.get("summary");
        @SuppressWarnings("unchecked")
        Map<String, Object> retrieval = (Map<String, Object>) summary.get("retrieval");
        @SuppressWarnings("unchecked")
        Map<String, Object> hitRate = (Map<String, Object>) retrieval.get("hit_rate_at_k");
        @SuppressWarnings("unchecked")
        Map<String, Object> answers = (Map<String, Object>) summary.get("answers");
        @SuppressWarnings("unchecked")
        Map<String, Object> runsPassed = (Map<String, Object>) answers.get("runs_passed");
        assertThat(hitRate.get("total")).isEqualTo(13);
        assertThat(runsPassed.get("total")).isEqualTo(15);
        assertThat(summary.get("errors")).isEqualTo(0);
        for (Map<String, Object> result : questions) {
            @SuppressWarnings("unchecked")
            Map<String, Object> questionRetrieval = (Map<String, Object>) result.get("retrieval");
            @SuppressWarnings("unchecked")
            List<String> retrievedDocs = (List<String>) questionRetrieval.get("retrieved_docs");
            assertThat(retrievedDocs).doesNotContain("04-politica-trabajo-hibrido-2023.md");
        }
    }
}
