package es.clavei.coworkrag.adapters.fake;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * Bolsa de palabras con hash, el mismo algoritmo que {@code FakeEmbedder} de Python.
 * El mismo texto produce el mismo vector, sin red.
 */
public final class FakeEmbeddingModel implements EmbeddingModel {

    private static final Pattern WORD = Pattern.compile("\\w+", Pattern.UNICODE_CHARACTER_CLASS);

    private final int dimension;

    public FakeEmbeddingModel(int dimension) {
        if (dimension < 1) {
            throw new IllegalArgumentException("dimension must be >= 1");
        }
        this.dimension = dimension;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<String> texts = request.getInstructions();
        List<Embedding> embeddings = new ArrayList<>(texts.size());
        for (int index = 0; index < texts.size(); index++) {
            embeddings.add(new Embedding(embedText(texts.get(index)), index));
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public float[] embed(Document document) {
        String text = document.isText() ? document.getText() : "";
        return embedText(text);
    }

    @Override
    public int dimensions() {
        return this.dimension;
    }

    private float[] embedText(String text) {
        float[] vector = new float[this.dimension];
        String source = text == null ? "" : text.toLowerCase(Locale.ROOT);
        Matcher matcher = WORD.matcher(source);
        while (matcher.find()) {
            byte[] digest = sha256(matcher.group());
            long unsigned = ((digest[0] & 0xFFL) << 24)
                    | ((digest[1] & 0xFFL) << 16)
                    | ((digest[2] & 0xFFL) << 8)
                    | (digest[3] & 0xFFL);
            int position = (int) (unsigned % this.dimension);
            float sign = (digest[4] & 0xFF) % 2 == 0 ? 1.0f : -1.0f;
            vector[position] += sign;
        }
        return l2Normalize(vector);
    }

    private static byte[] sha256(String word) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(word.getBytes(StandardCharsets.UTF_8));
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static float[] l2Normalize(float[] vector) {
        double sum = 0.0;
        for (float value : vector) {
            sum += (double) value * value;
        }
        double norm = Math.sqrt(sum);
        if (norm == 0.0) {
            return vector;
        }
        float[] normalized = new float[vector.length];
        for (int index = 0; index < vector.length; index++) {
            normalized[index] = (float) (vector[index] / norm);
        }
        return normalized;
    }
}
