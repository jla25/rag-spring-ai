package es.clavei.coworkrag.domain.model;

import java.util.List;

/** Salida estructurada que se espera del juez de fidelidad. */
public record JudgeOutput(List<ClaimCheck> claims) {

    public JudgeOutput {
        claims = List.copyOf(claims);
    }
}
