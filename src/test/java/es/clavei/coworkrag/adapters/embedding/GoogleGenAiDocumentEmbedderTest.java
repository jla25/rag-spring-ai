package es.clavei.coworkrag.adapters.embedding;

import es.clavei.coworkrag.domain.error.ProviderException;
import es.clavei.coworkrag.domain.error.ProviderTimeoutException;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;

import com.google.genai.errors.ClientException;
import com.google.genai.errors.ServerException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class GoogleGenAiDocumentEmbedderTest {

    @Test
    void documentsAndQueriesUseDifferentTasks() {
        RecordingCall call = new RecordingCall(2);
        GoogleGenAiDocumentEmbedder embedder = embedder(call, 0);

        embedder.embedDocuments(List.of("fragmento"));
        embedder.embedQuery("pregunta");

        assertThat(call.tasks).containsExactly(
                GoogleGenAiDocumentEmbedder.DOCUMENT_TASK,
                GoogleGenAiDocumentEmbedder.QUERY_TASK);
        assertThat(call.batches).containsExactly(List.of("fragmento"), List.of("pregunta"));
    }

    @Test
    void batchesOfOneHundred() {
        RecordingCall call = new RecordingCall(2);
        List<String> texts = new ArrayList<>();
        for (int index = 0; index < 101; index++) {
            texts.add("texto " + index);
        }

        assertThat(embedder(call, 0).embedDocuments(texts)).hasSize(101);
        assertThat(call.batches).hasSize(2);
        assertThat(call.batches.get(0)).hasSize(100);
        assertThat(call.batches.get(1)).containsExactly("texto 100");
    }

    @Test
    void emptyDocumentsDoNotCallTheProvider() {
        RecordingCall call = new RecordingCall(2);
        assertThat(embedder(call, 0).embedDocuments(List.of())).isEmpty();
        assertThat(call.tasks).isEmpty();
    }

    @Test
    void vectorsAreUnitLength() {
        RecordingCall call = new RecordingCall(2);
        call.values = List.of(3.0f, 0.0f);
        float[] vector = embedder(call, 0).embedQuery("pregunta");
        double sum = 0.0;
        for (float value : vector) {
            sum += (double) value * value;
        }
        assertThat(Math.sqrt(sum)).isCloseTo(1.0, within(1e-5));
    }

    @Test
    void aWrongSizeIsRejected() {
        RecordingCall call = new RecordingCall(2);
        call.values = List.of(1.0f);
        assertThatThrownBy(() -> embedder(call, 0).embedDocuments(List.of("a")))
                .isInstanceOf(ProviderException.class)
                .hasMessageContaining("size different from 2");
    }

    @Test
    void aRateLimitIsRetried() {
        RecordingCall call = new RecordingCall(2);
        call.failures.add(new ClientException(429, "RESOURCE_EXHAUSTED", "quota"));
        List<Long> sleeps = new ArrayList<>();

        assertThat(embedder(call, 1, sleeps).embedDocuments(List.of("a"))).hasSize(1);
        assertThat(call.tasks).hasSize(2);
        assertThat(sleeps).containsExactly(1L);
    }

    @Test
    void aBadRequestIsNotRetried() {
        RecordingCall call = new RecordingCall(2);
        call.failures.add(new ClientException(400, "INVALID_ARGUMENT", "bad"));

        assertThatThrownBy(() -> embedder(call, 2).embedDocuments(List.of("a")))
                .isInstanceOf(ProviderException.class)
                .hasMessageContaining("rejected");
        assertThat(call.tasks).hasSize(1);
    }

    @Test
    void aServerErrorGivesUpAfterTheRetries() {
        RecordingCall call = new RecordingCall(2);
        call.failures.add(new ServerException(503, "UNAVAILABLE", "down"));
        call.failures.add(new ServerException(503, "UNAVAILABLE", "down"));

        assertThatThrownBy(() -> embedder(call, 1).embedDocuments(List.of("a")))
                .isInstanceOf(ProviderException.class)
                .hasMessageContaining("failed");
        assertThat(call.tasks).hasSize(2);
    }

    @Test
    void aTimeoutBecomesProviderTimeout() {
        RecordingCall call = new RecordingCall(2);
        call.failures.add(new RuntimeException(new SocketTimeoutException("timed out")));

        assertThatThrownBy(() -> embedder(call, 0).embedQuery("pregunta"))
                .isInstanceOf(ProviderTimeoutException.class)
                .hasMessageContaining("timed out");
    }

    private static GoogleGenAiDocumentEmbedder embedder(RecordingCall call, int maxRetries) {
        return embedder(call, maxRetries, new ArrayList<>());
    }

    private static GoogleGenAiDocumentEmbedder embedder(
            RecordingCall call, int maxRetries, List<Long> sleeps) {
        return new GoogleGenAiDocumentEmbedder("gemini-embedding-001", 2, maxRetries, sleeps::add, call);
    }

    private static final class RecordingCall implements GoogleGenAiDocumentEmbedder.BatchCall {

        private final List<String> tasks = new ArrayList<>();
        private final List<List<String>> batches = new ArrayList<>();
        private final List<RuntimeException> failures = new ArrayList<>();
        private List<Float> values;

        private RecordingCall(int dimension) {
            this.values = new ArrayList<>();
            for (int index = 0; index < dimension; index++) {
                this.values.add(1.0f);
            }
        }

        @Override
        public List<List<Float>> embed(List<String> texts, String taskType) {
            this.tasks.add(taskType);
            this.batches.add(List.copyOf(texts));
            if (!this.failures.isEmpty()) {
                throw this.failures.remove(0);
            }
            List<List<Float>> vectors = new ArrayList<>();
            for (int index = 0; index < texts.size(); index++) {
                vectors.add(this.values);
            }
            return vectors;
        }
    }
}
