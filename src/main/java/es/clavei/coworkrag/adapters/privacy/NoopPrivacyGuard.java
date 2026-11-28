package es.clavei.coworkrag.adapters.privacy;

import es.clavei.coworkrag.domain.model.RedactionResult;
import es.clavei.coworkrag.domain.port.PrivacyGuard;

import java.util.List;

/** No enmascara. Solo con {@code rag.privacy.enabled=false} (experimentos, nunca producción). */
public final class NoopPrivacyGuard implements PrivacyGuard {

    @Override
    public RedactionResult redact(String text) {
        return new RedactionResult(text, List.of());
    }
}
