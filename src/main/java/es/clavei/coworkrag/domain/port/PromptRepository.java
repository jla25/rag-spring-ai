package es.clavei.coworkrag.domain.port;

/** Carga una plantilla de prompt por nombre y versión. */
public interface PromptRepository {

    String get(String name, String version);
}
