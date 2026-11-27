package es.clavei.coworkrag.domain.port;

import es.clavei.coworkrag.domain.model.RedactionResult;

/** Enmascara datos personales antes de que el texto salga del servicio. */
public interface PrivacyGuard {

    RedactionResult redact(String text);
}
