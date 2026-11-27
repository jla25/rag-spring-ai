package es.clavei.coworkrag.domain.model;

/** Afirmación atómica y si las fuentes citadas la respaldan. */
public record ClaimCheck(String claim, boolean supported) {
}
