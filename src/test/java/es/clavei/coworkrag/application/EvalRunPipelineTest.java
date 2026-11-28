package es.clavei.coworkrag.application;

import es.clavei.coworkrag.adapters.fake.FakeChatModel;
import es.clavei.coworkrag.adapters.privacy.NoopPrivacyGuard;
import es.clavei.coworkrag.adapters.prompts.FilePromptRepository;
import es.clavei.coworkrag.adapters.store.JdbcEvalRunStore;
import es.clavei.coworkrag.domain.error.EvalConflictException;
import es.clavei.coworkrag.domain.error.EvalNotFoundException;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.ChunkRetriever;
import es.clavei.coworkrag.rag.advisor.RagChatClients;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class EvalRunPipelineTest {

    static {
        System.setProperty("ryuk.disabled", "true");
    }

    private static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse("pgvector/pgvector:pg17")
            .asCompatibleSubstituteFor("postgres");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(POSTGRES_IMAGE)
            .withDatabaseName("rag")
            .withUsername("rag")
            .withPassword("rag");

    @Test
    void repeatsZeroMeasuresHybridRetrievalAndARestartFailsTheActiveRow() {
        HikariConfig hikari = new HikariConfig();
        hikari.setJdbcUrl(POSTGRES.getJdbcUrl());
        hikari.setUsername(POSTGRES.getUsername());
        hikari.setPassword(POSTGRES.getPassword());
        HikariDataSource dataSource = new HikariDataSource(hikari);
        try {
            Flyway.configure().dataSource(dataSource).load().migrate();
            JdbcClient jdbc = JdbcClient.create(dataSource);
            JdbcEvalRunStore store = new JdbcEvalRunStore(jdbc);
            CountingRetriever vector = new CountingRetriever();
            CountingRetriever hybrid = new CountingRetriever();
            FakeChatModel llm = new FakeChatModel();
            DeferredExecutor executor = new DeferredExecutor();
            EvalRunService service = new EvalRunService(
                    store,
                    Path.of("eval/datasets"),
                    new RetrievalService(vector, hybrid, "vector", 5, 0.0, 1000, new NoopPrivacyGuard()),
                    new NoopPrivacyGuard(),
                    query(vector, hybrid, llm),
                    null,
                    (promptVersion, retrievalMode, topK, threshold, judge) -> {
                        Map<String, Object> config = new LinkedHashMap<>();
                        config.put("prompt_version", promptVersion);
                        config.put("retrieval_mode", retrievalMode);
                        config.put("top_k", topK);
                        config.put("similarity_threshold", threshold);
                        if (judge) {
                            config.put("self_evaluation", "autoevaluación");
                        }
                        return config;
                    },
                    executor,
                    1,
                    Duration.ZERO,
                    "v3",
                    "vector",
                    5,
                    0.0);

            List<String> names = service.datasets().stream().map(EvalDataset::name).toList();
            assertThat(names).containsExactly("main", "lexical", "conditions", "offtopic");
            assertThat(service.datasets().get(0).questions()).hasSize(15);
            assertThatThrownBy(() -> service.start(launch("nope", "missing")))
                    .isInstanceOf(EvalNotFoundException.class);

            EvalRunService.Started started = service.start(new EvalLaunch(
                    "main", "repeats-zero", 0, true, "0s", "v2", "hybrid", 2, 0.1));
            assertThat(started.status()).isEqualTo("queued");
            assertThatThrownBy(() -> service.start(launch("main", "second")))
                    .isInstanceOf(EvalConflictException.class);

            executor.drain();

            Map<String, Object> report = service.report(started.runId());
            assertThat(report.get("label")).isEqualTo("repeats-zero");
            assertThat((List<?>) report.get("questions")).hasSize(15);
            @SuppressWarnings("unchecked")
            Map<String, Object> summary = (Map<String, Object>) report.get("summary");
            @SuppressWarnings("unchecked")
            Map<String, Object> retrieval = (Map<String, Object>) summary.get("retrieval");
            @SuppressWarnings("unchecked")
            Map<String, Object> hitRate = (Map<String, Object>) retrieval.get("hit_rate_at_k");
            assertThat(((Number) hitRate.get("total")).intValue()).isEqualTo(13);
            @SuppressWarnings("unchecked")
            Map<String, Object> config = (Map<String, Object>) report.get("config");
            assertThat(config.get("retrieval_mode")).isEqualTo("hybrid");
            assertThat(((Number) config.get("top_k")).intValue()).isEqualTo(2);
            assertThat(config.get("prompt_version")).isEqualTo("v2");
            assertThat(config.get("self_evaluation")).isEqualTo("autoevaluación");
            assertThat(hybrid.calls).isEqualTo(15);
            assertThat(hybrid.lastTopK).isEqualTo(2);
            assertThat(vector.calls).isZero();
            assertThat(llm.callCount()).isZero();
            assertThat(service.get(started.runId()).status()).isEqualTo("done");
            assertThat(((Number) service.get(started.runId()).progress().get("done")).intValue()).isEqualTo(15);

            UUID stuck = UUID.randomUUID();
            jdbc.sql("""
                    INSERT INTO eval_runs (run_id, label, dataset, status, params, config)
                    VALUES (:id, 'stuck', 'main', 'running', CAST(:params AS jsonb), CAST(:config AS jsonb))
                    """)
                    .param("id", stuck)
                    .param("params", "{}")
                    .param("config", "{}")
                    .update();
            service.recoverInterrupted();
            assertThat(store.find(stuck).orElseThrow().status()).isEqualTo("failed");
            assertThat(store.find(stuck).orElseThrow().error()).isEqualTo("interrumpida por reinicio");
            assertThat(service.get(started.runId()).status()).isEqualTo("done");
        }
        finally {
            dataSource.close();
        }
    }

    private static RagQueryService query(ChunkRetriever vector, ChunkRetriever hybrid, FakeChatModel llm) {
        return new RagQueryService(
                RagChatClients.create(llm, new NoopPrivacyGuard(), false, vector, hybrid, new FilePromptRepository(Path.of("prompts"))),
                new FilePromptRepository(Path.of("prompts")),
                new RagRuntimeSettings("v3", "vector", 5, 0.0),
                1000);
    }

    private static EvalLaunch launch(String dataset, String label) {
        return new EvalLaunch(dataset, label, null, null, null, null, null, null, null);
    }

    private static final class CountingRetriever implements ChunkRetriever {

        private int calls;
        private int lastTopK;

        @Override
        public List<RetrievedChunk> retrieve(String question, int topK) {
            this.calls++;
            this.lastTopK = topK;
            return List.of();
        }
    }

    private static final class DeferredExecutor implements Executor {

        private final List<Runnable> pending = new ArrayList<>();

        @Override
        public void execute(Runnable command) {
            this.pending.add(command);
        }

        void drain() {
            List<Runnable> batch = List.copyOf(this.pending);
            this.pending.clear();
            for (Runnable command : batch) {
                command.run();
            }
        }
    }
}
