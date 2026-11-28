package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Separa citas recuperadas de las inventadas. Las válidas conservan el orden y sin duplicados. */
public final class Citations {

    private Citations() {
    }

    public static Result validate(List<String> cited, List<RetrievedChunk> retrieved) {
        Set<String> retrievedIds = retrieved.stream()
                .map(chunk -> chunk.chunk().chunkId())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<String> valid = new ArrayList<>();
        List<String> discarded = new ArrayList<>();
        for (String chunkId : cited) {
            if (retrievedIds.contains(chunkId)) {
                if (!valid.contains(chunkId)) {
                    valid.add(chunkId);
                }
            }
            else {
                discarded.add(chunkId);
            }
        }
        return new Result(List.copyOf(valid), List.copyOf(discarded));
    }

    public record Result(List<String> valid, List<String> discarded) {

        public Result {
            valid = List.copyOf(valid);
            discarded = List.copyOf(discarded);
        }
    }
}
