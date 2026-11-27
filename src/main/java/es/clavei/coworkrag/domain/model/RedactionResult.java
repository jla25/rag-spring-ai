package es.clavei.coworkrag.domain.model;

import java.util.List;

/** Texto ya enmascarado y los tipos detectados, nunca los valores. */
public record RedactionResult(String text, List<String> redactions) {

    public RedactionResult {
        redactions = List.copyOf(redactions);
    }
}
