package es.clavei.coworkrag.domain.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChunkTest {

    @Test
    void negativeChunkIndexIsRejected() {
        assertThatThrownBy(() -> new Chunk("chunk", "doc", -1, "section", null, "text"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
