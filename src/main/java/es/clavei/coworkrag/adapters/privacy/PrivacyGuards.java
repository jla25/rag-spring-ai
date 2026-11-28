package es.clavei.coworkrag.adapters.privacy;

import es.clavei.coworkrag.domain.port.PrivacyGuard;

/** Elige el guard según {@code rag.privacy.enabled}. */
public final class PrivacyGuards {

    private PrivacyGuards() {
    }

    public static PrivacyGuard create(boolean enabled) {
        return enabled ? new RegexPrivacyGuard() : new NoopPrivacyGuard();
    }
}
