package es.clavei.coworkrag.adapters.embedding;

import es.clavei.coworkrag.adapters.fake.FakeEmbeddingModel;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class ProfileEmbedderTest {

    private final ProfileEmbedder embedder = new ProfileEmbedder(new FakeEmbeddingModel(32), 32);

    @Test
    void sameTextProducesTheSameVector() {
        float[] first = embedder.embedQuery("Las vacaciones se solicitan en Gente.");
        float[] second = embedder.embedDocuments(List.of("Las vacaciones se solicitan en Gente.")).get(0);
        assertThat(first).containsExactly(second);
    }

    @Test
    void vectorsAreUnitLength() {
        float[] vector = embedder.embedQuery("nómina y aguinaldo");
        double sum = 0.0;
        for (float value : vector) {
            sum += (double) value * value;
        }
        assertThat(Math.sqrt(sum)).isCloseTo(1.0, within(1e-5));
    }

    @Test
    void emptyListReturnsEmpty() {
        assertThat(embedder.embedDocuments(List.of())).isEmpty();
    }

    @Test
    void moreThanOneBatchStillWorks() {
        List<String> texts = new ArrayList<>();
        for (int index = 0; index < 101; index++) {
            texts.add("texto " + index);
        }
        assertThat(embedder.embedDocuments(texts)).hasSize(101);
    }
}
