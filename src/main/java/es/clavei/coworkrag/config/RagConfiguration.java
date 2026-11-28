package es.clavei.coworkrag.config;

import es.clavei.coworkrag.adapters.chunking.SectionChunker;
import es.clavei.coworkrag.adapters.embedding.GoogleGenAiDocumentEmbedder;
import es.clavei.coworkrag.adapters.embedding.ProfileEmbedder;
import es.clavei.coworkrag.adapters.loaders.MarkdownLoader;
import es.clavei.coworkrag.adapters.loaders.PdfLoader;
import es.clavei.coworkrag.adapters.privacy.PrivacyGuards;
import es.clavei.coworkrag.adapters.prompts.FilePromptRepository;
import es.clavei.coworkrag.adapters.retrieval.HybridDocumentRetriever;
import es.clavei.coworkrag.adapters.retrieval.VectorDocumentRetriever;
import es.clavei.coworkrag.adapters.store.JdbcChunkStore;
import es.clavei.coworkrag.adapters.store.JdbcEvalRunStore;
import es.clavei.coworkrag.application.CalibrationService;
import es.clavei.coworkrag.application.EvalConfigPhoto;
import es.clavei.coworkrag.application.EvalRunService;
import es.clavei.coworkrag.application.IngestionService;
import es.clavei.coworkrag.application.RagQueryService;
import es.clavei.coworkrag.application.RagRuntimeSettings;
import es.clavei.coworkrag.evaluation.FaithfulnessJudge;
import es.clavei.coworkrag.application.RetrievalService;
import es.clavei.coworkrag.domain.port.ChunkStore;
import es.clavei.coworkrag.domain.port.Chunker;
import es.clavei.coworkrag.domain.port.DocumentEmbedder;
import es.clavei.coworkrag.domain.port.DocumentLoader;
import es.clavei.coworkrag.domain.port.EvalRunStore;
import es.clavei.coworkrag.domain.port.PrivacyGuard;
import es.clavei.coworkrag.domain.port.PromptRepository;
import es.clavei.coworkrag.rag.advisor.RagChatClients;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Registra {@link RagProperties} y los beans de ingesta. */
@Configuration
@EnableConfigurationProperties(RagProperties.class)
public class RagConfiguration {

    @Bean
    MarkdownLoader markdownLoader() {
        return new MarkdownLoader(null);
    }

    @Bean
    PdfLoader pdfLoader() {
        return new PdfLoader(null);
    }

    @Bean
    SectionChunker sectionChunker(RagProperties properties) {
        return new SectionChunker(properties.chunking().maxTokens(), properties.chunking().overlapTokens());
    }

    @Bean
    JdbcChunkStore jdbcChunkStore(
            JdbcClient jdbc,
            PlatformTransactionManager transactionManager,
            RagProperties properties,
            Environment environment) {
        int dimension = properties.embedding().dimension();
        String provider;
        String model;
        if (environment.matchesProfiles("fake")) {
            provider = "fake";
            model = "bag-of-words";
        } else if ("google-genai".equals(environment.getProperty("spring.ai.model.embedding.text"))) {
            provider = "google-genai";
            model = environment.getProperty(
                    "spring.ai.google.genai.embedding.text.model", "gemini-embedding-001");
        } else if ("openai".equals(environment.getProperty("spring.ai.model.embedding"))) {
            provider = "openai";
            model = environment.getProperty("spring.ai.openai.embedding.model", "unknown");
        } else if ("ollama".equals(environment.getProperty("spring.ai.model.embedding"))) {
            provider = "ollama";
            model = environment.getProperty("spring.ai.ollama.embedding.model", "unknown");
        } else {
            provider = "unknown";
            model = "unknown";
        }
        String profileId = provider + ":" + model + ":" + dimension;
        return new JdbcChunkStore(
                jdbc, new TransactionTemplate(transactionManager), profileId, provider, model, dimension);
    }

    @Bean
    DocumentEmbedder documentEmbedder(
            ObjectProvider<EmbeddingModel> embeddingModel,
            Environment environment,
            RagProperties properties) {
        int dimension = properties.embedding().dimension();
        if ("google-genai".equals(environment.getProperty("spring.ai.model.embedding.text"))) {
            String model = environment.getProperty(
                    "spring.ai.google.genai.embedding.text.model", "gemini-embedding-001");
            int attempts = environment.getProperty("spring.ai.retry.max-attempts", Integer.class, 3);
            return new GoogleGenAiDocumentEmbedder(
                    environment.getProperty("spring.ai.google.genai.api-key"),
                    model,
                    dimension,
                    properties.generation().timeout(),
                    Math.max(0, attempts - 1));
        }
        return new ProfileEmbedder(embeddingModel.getObject(), dimension);
    }

    @Bean
    IngestionService ingestionService(
            List<DocumentLoader> loaders,
            Chunker chunker,
            DocumentEmbedder embedder,
            ChunkStore store,
            RagProperties properties) {
        return new IngestionService(loaders, chunker, embedder, store, Path.of(properties.docsPath()));
    }

    @Bean
    VectorDocumentRetriever vectorDocumentRetriever(
            DocumentEmbedder embedder, ChunkStore store, RagProperties properties) {
        return new VectorDocumentRetriever(
                embedder,
                store,
                properties.retrieval().includeObsolete(),
                properties.retrieval().topK());
    }

    @Bean
    HybridDocumentRetriever hybridDocumentRetriever(
            DocumentEmbedder embedder, ChunkStore store, RagProperties properties) {
        return new HybridDocumentRetriever(
                embedder,
                store,
                properties.retrieval().includeObsolete(),
                properties.retrieval().rrfK(),
                properties.retrieval().topK());
    }

    @Bean
    RetrievalService retrievalService(
            VectorDocumentRetriever vectorDocumentRetriever,
            HybridDocumentRetriever hybridDocumentRetriever,
            RagProperties properties) {
        String mode = properties.retrieval().mode().name().toLowerCase(Locale.ROOT);
        return new RetrievalService(
                vectorDocumentRetriever,
                hybridDocumentRetriever,
                mode,
                properties.retrieval().topK(),
                properties.embedding().similarityThreshold(),
                properties.api().maxQuestionChars(),
                privacyGuard(properties));
    }

    @Bean
    FilePromptRepository filePromptRepository(RagProperties properties) {
        return new FilePromptRepository(Path.of(properties.promptsPath()));
    }

    @Bean
    PrivacyGuard privacyGuard(RagProperties properties) {
        return PrivacyGuards.create(properties.privacy().enabled());
    }

    @Bean
    ChatClient ragChatClient(
            ChatModel chatModel,
            PrivacyGuard privacyGuard,
            VectorDocumentRetriever vectorDocumentRetriever,
            HybridDocumentRetriever hybridDocumentRetriever,
            PromptRepository promptRepository,
            RagProperties properties) {
        return RagChatClients.create(
                chatModel,
                privacyGuard,
                properties.privacy().enabled(),
                vectorDocumentRetriever,
                hybridDocumentRetriever,
                promptRepository);
    }

    @Bean
    RagQueryService ragQueryService(
            ChatClient ragChatClient, PromptRepository promptRepository, RagProperties properties) {
        String mode = properties.retrieval().mode().name().toLowerCase(Locale.ROOT);
        RagRuntimeSettings settings = new RagRuntimeSettings(
                properties.generation().promptVersion(),
                mode,
                properties.retrieval().topK(),
                properties.embedding().similarityThreshold());
        return new RagQueryService(
                ragChatClient, promptRepository, settings, properties.api().maxQuestionChars());
    }

    @Bean
    FaithfulnessJudge faithfulnessJudge(
            ChatModel chatModel, PromptRepository promptRepository, RagProperties properties) {
        return new FaithfulnessJudge(
                chatModel,
                promptRepository,
                properties.eval().judgePromptVersion(),
                properties.eval().judgeModel());
    }

    @Bean
    EvalRunStore evalRunStore(JdbcClient jdbc) {
        return new JdbcEvalRunStore(jdbc);
    }

    @Bean(destroyMethod = "close")
    ExecutorService evalExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean
    EvalConfigPhoto evalConfigPhoto(Environment environment, RagProperties properties) {
        return (promptVersion, retrievalMode, topK, similarityThreshold, judge) -> EvalSnapshots.take(
                environment, properties, promptVersion, retrievalMode, topK, similarityThreshold, judge);
    }

    @Bean
    CalibrationService calibrationService(
            RetrievalService retrievalService,
            EvalConfigPhoto evalConfigPhoto,
            RagProperties properties) {
        return new CalibrationService(
                retrievalService,
                Path.of(properties.datasetsPath()),
                evalConfigPhoto,
                properties.generation().promptVersion(),
                properties.retrieval().topK(),
                properties.embedding().similarityThreshold());
    }

    @Bean
    EvalRunService evalRunService(
            EvalRunStore evalRunStore,
            RetrievalService retrievalService,
            PrivacyGuard privacyGuard,
            RagQueryService ragQueryService,
            FaithfulnessJudge faithfulnessJudge,
            EvalConfigPhoto evalConfigPhoto,
            ExecutorService evalExecutor,
            RagProperties properties) {
        String mode = properties.retrieval().mode().name().toLowerCase(Locale.ROOT);
        return new EvalRunService(
                evalRunStore,
                Path.of(properties.datasetsPath()),
                retrievalService,
                privacyGuard,
                ragQueryService,
                faithfulnessJudge,
                evalConfigPhoto,
                evalExecutor,
                properties.eval().defaultRepeats(),
                properties.eval().delayBetweenCalls(),
                properties.generation().promptVersion(),
                mode,
                properties.retrieval().topK(),
                properties.embedding().similarityThreshold());
    }

    @Bean
    ApplicationRunner migrateSchemaAndRecoverEvalRuns(DataSource dataSource, EvalRunService evalRunService) {
        return args -> {
            Flyway.configure()
                    .dataSource(dataSource)
                    .baselineOnMigrate(true)
                    .baselineVersion("2")
                    .load()
                    .migrate();
            evalRunService.recoverInterrupted();
        };
    }
}
