package es.clavei.coworkrag.adapters.embedding;

import es.clavei.coworkrag.domain.error.ProviderException;
import es.clavei.coworkrag.domain.error.ProviderTimeoutException;
import es.clavei.coworkrag.domain.port.DocumentEmbedder;

import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;

import com.google.genai.Client;
import com.google.genai.errors.ClientException;
import com.google.genai.errors.ServerException;
import com.google.genai.types.ContentEmbedding;
import com.google.genai.types.EmbedContentConfig;
import com.google.genai.types.EmbedContentResponse;
import com.google.genai.types.HttpOptions;

import org.springframework.beans.factory.DisposableBean;

/**
 * Embeddings de Gemini con el SDK oficial. Spring AI 2.0.2 no incluye
 * {@code GoogleGenAiTextEmbeddingModel}, así que este adaptador ocupa su sitio.
 * Indexar usa {@code RETRIEVAL_DOCUMENT} y preguntar {@code RETRIEVAL_QUERY}.
 */
public final class GoogleGenAiDocumentEmbedder implements DocumentEmbedder, DisposableBean {

    static final String DOCUMENT_TASK = "RETRIEVAL_DOCUMENT";
    static final String QUERY_TASK = "RETRIEVAL_QUERY";
    private static final int BATCH_SIZE = 100;

    private final String model;
    private final int dimension;
    private final int maxRetries;
    private final LongConsumer sleepSeconds;
    private final BatchCall call;
    private final Client client;

    public GoogleGenAiDocumentEmbedder(
            String apiKey, String model, int dimension, Duration timeout, int maxRetries) {
        this(model, dimension, maxRetries, GoogleGenAiDocumentEmbedder::sleepSeconds, open(apiKey, model, dimension, timeout));
    }

    GoogleGenAiDocumentEmbedder(
            String model, int dimension, int maxRetries, LongConsumer sleepSeconds, BatchCall call) {
        this(model, dimension, maxRetries, sleepSeconds, call, null);
    }

    private GoogleGenAiDocumentEmbedder(
            String model, int dimension, int maxRetries, LongConsumer sleepSeconds, Session session) {
        this(model, dimension, maxRetries, sleepSeconds, session.call(), session.client());
    }

    private GoogleGenAiDocumentEmbedder(
            String model,
            int dimension,
            int maxRetries,
            LongConsumer sleepSeconds,
            BatchCall call,
            Client client) {
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("embedding model is required");
        }
        if (dimension < 1) {
            throw new IllegalArgumentException("dimension must be >= 1");
        }
        this.model = model.strip();
        this.dimension = dimension;
        this.maxRetries = Math.max(0, maxRetries);
        this.sleepSeconds = sleepSeconds;
        this.call = call;
        this.client = client;
    }

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += BATCH_SIZE) {
            int end = Math.min(start + BATCH_SIZE, texts.size());
            vectors.addAll(embed(texts.subList(start, end), DOCUMENT_TASK));
        }
        return List.copyOf(vectors);
    }

    @Override
    public float[] embedQuery(String text) {
        return embed(List.of(text == null ? "" : text), QUERY_TASK).get(0);
    }

    @Override
    public void destroy() {
        if (this.client != null) {
            this.client.close();
        }
    }

    private List<float[]> embed(List<String> texts, String taskType) {
        List<List<Float>> raw = callWithRetries(texts, taskType);
        if (raw.size() != texts.size()) {
            throw new ProviderException(
                    "Gemini returned " + raw.size() + " embeddings for " + texts.size() + " texts");
        }
        List<float[]> vectors = new ArrayList<>(raw.size());
        for (List<Float> values : raw) {
            float[] vector = l2Normalize(toFloats(values));
            if (vector.length != this.dimension) {
                throw new ProviderException(
                        "Gemini returned vectors with a size different from " + this.dimension);
            }
            vectors.add(vector);
        }
        return vectors;
    }

    private List<List<Float>> callWithRetries(List<String> texts, String taskType) {
        int attempt = 0;
        while (true) {
            try {
                return this.call.embed(texts, taskType);
            }
            catch (RuntimeException exception) {
                if (!retryable(exception) || attempt >= this.maxRetries) {
                    throw mapped(exception);
                }
                this.sleepSeconds.accept(1L << attempt);
                attempt++;
            }
        }
    }

    private static boolean retryable(RuntimeException exception) {
        if (exception instanceof ProviderException) {
            return false;
        }
        if (exception instanceof ClientException client) {
            return client.code() == 429;
        }
        if (exception instanceof ServerException) {
            return true;
        }
        return timedOut(exception);
    }

    private static RuntimeException mapped(RuntimeException exception) {
        if (exception instanceof ProviderException provider) {
            return provider;
        }
        if (exception instanceof ClientException) {
            return new ProviderException(
                    "Gemini embeddings rejected the request: " + exception.getMessage(), exception);
        }
        if (exception instanceof ServerException) {
            return new ProviderException("Gemini embeddings failed: " + exception.getMessage(), exception);
        }
        if (timedOut(exception)) {
            return new ProviderTimeoutException(
                    "Gemini embeddings timed out: " + exception.getMessage(), exception);
        }
        return new ProviderException("Embeddings failed: " + exception.getMessage(), exception);
    }

    private static boolean timedOut(Throwable exception) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof InterruptedIOException || current.getClass().getSimpleName().contains("Timeout")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static Session open(String apiKey, String model, int dimension, Duration timeout) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("Gemini API key is required");
        }
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("embedding model is required");
        }
        if (dimension < 1) {
            throw new IllegalArgumentException("dimension must be >= 1");
        }
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("embedding timeout must be positive");
        }
        String name = model.strip();
        Client created = Client.builder()
                .apiKey(apiKey.strip())
                .httpOptions(HttpOptions.builder().timeout((int) Math.min(timeout.toMillis(), Integer.MAX_VALUE)).build())
                .build();
        BatchCall call = (texts, taskType) -> read(created.models.embedContent(
                name,
                texts,
                EmbedContentConfig.builder().taskType(taskType).outputDimensionality(dimension).build()));
        return new Session(created, call);
    }

    private static List<List<Float>> read(EmbedContentResponse response) {
        List<ContentEmbedding> embeddings = response.embeddings().orElse(List.of());
        List<List<Float>> vectors = new ArrayList<>(embeddings.size());
        for (ContentEmbedding embedding : embeddings) {
            vectors.add(embedding.values().orElse(List.of()));
        }
        return vectors;
    }

    private static float[] toFloats(List<Float> values) {
        float[] vector = new float[values.size()];
        for (int index = 0; index < values.size(); index++) {
            Float value = values.get(index);
            if (value == null) {
                throw new ProviderException("Gemini returned an empty embedding value");
            }
            vector[index] = value;
        }
        return vector;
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

    private static void sleepSeconds(long seconds) {
        try {
            Thread.sleep(Duration.ofSeconds(seconds));
        }
        catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ProviderException("Gemini embeddings were interrupted", exception);
        }
    }

    @FunctionalInterface
    interface BatchCall {
        List<List<Float>> embed(List<String> texts, String taskType);
    }

    private record Session(Client client, BatchCall call) {
    }
}
