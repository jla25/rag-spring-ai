package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.model.RedactionResult;
import es.clavei.coworkrag.domain.port.ChunkRetriever;
import es.clavei.coworkrag.domain.port.PrivacyGuard;

import java.util.List;
import java.util.Locale;

/** Elige el recuperador, valida la pregunta y calcula el umbral. */
public final class RetrievalService {

    private final ChunkRetriever vectorRetriever;
    private final ChunkRetriever hybridRetriever;
    private final String defaultMode;
    private final int defaultTopK;
    private final Double similarityThreshold;
    private final int maxQuestionChars;
    private final PrivacyGuard privacy;

    public RetrievalService(
            ChunkRetriever vectorRetriever,
            ChunkRetriever hybridRetriever,
            String defaultMode,
            int defaultTopK,
            Double similarityThreshold,
            int maxQuestionChars,
            PrivacyGuard privacy) {
        this.vectorRetriever = vectorRetriever;
        this.hybridRetriever = hybridRetriever;
        this.defaultMode = defaultMode == null ? "vector" : defaultMode.toLowerCase(Locale.ROOT);
        this.defaultTopK = defaultTopK;
        this.similarityThreshold = similarityThreshold;
        this.maxQuestionChars = maxQuestionChars;
        this.privacy = privacy;
    }

    public RetrievalReport retrieve(String question, Integer topK, String mode) {
        String text = question == null ? "" : question.strip();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("question must not be blank");
        }
        if (text.length() > maxQuestionChars) {
            throw new IllegalArgumentException("question must be at most " + maxQuestionChars + " characters");
        }
        int k = topK == null ? defaultTopK : topK;
        if (k < 1) {
            throw new IllegalArgumentException("topK must be >= 1");
        }
        RedactionResult masked = this.privacy.redact(text);
        ChunkRetriever retriever = retriever(mode);
        var chunks = retriever.retrieve(masked.text(), k);
        Double best = Relevance.bestSimilarity(chunks);
        boolean passed = similarityThreshold != null && Relevance.passes(chunks, similarityThreshold);
        return new RetrievalReport(chunks, best, similarityThreshold, passed, masked.redactions());
    }

    private ChunkRetriever retriever(String mode) {
        String effective = (mode == null || mode.isBlank()) ? defaultMode : mode.strip().toLowerCase(Locale.ROOT);
        if ("vector".equals(effective)) {
            return vectorRetriever;
        }
        if ("hybrid".equals(effective)) {
            return hybridRetriever;
        }
        throw new IllegalArgumentException("mode must be vector or hybrid");
    }
}
