package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class RelevanceTest {

    @Test
    void gatePassesWhenOneChunkReachesTheThreshold() {
        assertThat(Relevance.passes(List.of(retrieved("a#0", 0.42), retrieved("b#0", 0.71)), 0.7)).isTrue();
    }

    @Test
    void gateStopsWhenEveryChunkIsBelowTheThreshold() {
        assertThat(Relevance.passes(List.of(retrieved("a#0", 0.42), retrieved("b#0", 0.69)), 0.7)).isFalse();
    }

    @Test
    void gateStopsWhenNothingWasRetrieved() {
        assertThat(Relevance.passes(List.of(), 0.1)).isFalse();
        assertThat(Relevance.bestSimilarity(List.of())).isNull();
    }

    @Test
    void gateIgnoresChunksWithoutVectorScore() {
        assertThat(Relevance.bestSimilarity(List.of(retrieved("a#0", null), retrieved("b#0", 0.5))))
                .isCloseTo(0.5, within(1e-9));
        assertThat(Relevance.passes(List.of(retrieved("a#0", null)), 0.0)).isFalse();
    }

    private static RetrievedChunk retrieved(String chunkId, Double score) {
        Chunk chunk = new Chunk(chunkId, chunkId.split("#")[0], 0, "Doc > S", null, "t");
        return new RetrievedChunk(chunk, "Doc", DocumentStatus.CURRENT, score, null, 0.0);
    }
}
