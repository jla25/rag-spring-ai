package es.clavei.coworkrag.adapters.embedding;

import es.clavei.coworkrag.domain.error.ProviderException;
import es.clavei.coworkrag.domain.port.DocumentEmbedder;

import java.util.ArrayList;
import java.util.List;

import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * Envuelve {@link EmbeddingModel}: lotes de 100 y normalización L2.
 * El tipo de tarea por petición no existe en {@code EmbeddingOptions} 2.0.2.
 */
public final class ProfileEmbedder implements DocumentEmbedder {

    private static final int BATCH_SIZE = 100;

    private final EmbeddingModel model;
    private final int dimension;

    public ProfileEmbedder(EmbeddingModel model, int dimension) {
        if (model == null) {
            throw new IllegalArgumentException("embedding model is required");
        }
        if (dimension < 1) {
            throw new IllegalArgumentException("dimension must be >= 1");
        }
        this.model = model;
        this.dimension = dimension;
    }

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += BATCH_SIZE) {
            int end = Math.min(start + BATCH_SIZE, texts.size());
            vectors.addAll(embedBatch(texts.subList(start, end)));
        }
        return List.copyOf(vectors);
    }

    @Override
    public float[] embedQuery(String text) {
        List<float[]> vectors = embedBatch(List.of(text == null ? "" : text));
        return vectors.get(0);
    }

    private List<float[]> embedBatch(List<String> texts) {
        try {
            EmbeddingOptions options = EmbeddingOptions.builder().dimensions(dimension).build();
            EmbeddingResponse response = model.call(new EmbeddingRequest(List.copyOf(texts), options));
            List<Embedding> embeddings = response.getResults();
            if (embeddings.size() != texts.size()) {
                throw new ProviderException(
                        "embedding model returned " + embeddings.size() + " embeddings for " + texts.size() + " texts");
            }
            List<float[]> vectors = new ArrayList<>(embeddings.size());
            for (Embedding embedding : embeddings) {
                float[] vector = l2Normalize(output(embedding));
                if (vector.length != dimension) {
                    throw new ProviderException(
                            "embedding model returned vectors with a size different from " + dimension);
                }
                vectors.add(vector);
            }
            return vectors;
        } catch (ProviderException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new ProviderException("Embeddings failed: " + exception.getMessage(), exception);
        }
    }

    private static float[] output(Embedding embedding) {
        float[] output = embedding.getOutput();
        return output == null ? new float[0] : output;
    }

    private static float[] l2Normalize(float[] vector) {
        double sum = 0.0;
        for (float value : vector) {
            sum += (double) value * value;
        }
        double norm = Math.sqrt(sum);
        if (norm == 0.0) {
            return vector.clone();
        }
        float[] normalized = new float[vector.length];
        for (int index = 0; index < vector.length; index++) {
            normalized[index] = (float) (vector[index] / norm);
        }
        return normalized;
    }
}
