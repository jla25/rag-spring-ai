package es.clavei.coworkrag.adapters.fake;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FakeEmbeddingModelTest {

    private final FakeEmbeddingModel model = new FakeEmbeddingModel(32);

    @Test
    void sameTextProducesTheSameVector() {
        assertThat(this.model.embed("alpha beta")).containsExactly(this.model.embed("alpha beta"));
    }

    @Test
    void oneWordUsesASingleUnitComponent() {
        float[] vector = this.model.embed("alpha");
        int nonZero = 0;
        float value = 0f;
        for (float component : vector) {
            if (component != 0f) {
                nonZero++;
                value = component;
            }
        }
        assertThat(vector).hasSize(32);
        assertThat(nonZero).isEqualTo(1);
        assertThat(Math.abs(value)).isEqualTo(1f);
    }

    @Test
    void emptyTextIsTheZeroVector() {
        assertThat(this.model.embed("")).containsOnly(0f);
    }

    @Test
    void alphaAndBetaLandOnDifferentPositions() {
        assertThat(nonZeroIndex(this.model.embed("alpha")))
                .isNotEqualTo(nonZeroIndex(this.model.embed("beta")));
    }

    private static int nonZeroIndex(float[] vector) {
        for (int index = 0; index < vector.length; index++) {
            if (vector[index] != 0f) {
                return index;
            }
        }
        return -1;
    }
}
