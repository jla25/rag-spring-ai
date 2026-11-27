package es.clavei.coworkrag.domain.model;

import java.util.List;

/** Proporción de afirmaciones respaldadas. {@code score} es nulo si no hay afirmaciones. */
public record FaithfulnessVerdict(Double score, int claimsTotal, List<String> unsupportedClaims) {

    public FaithfulnessVerdict {
        unsupportedClaims = List.copyOf(unsupportedClaims);
    }
}
