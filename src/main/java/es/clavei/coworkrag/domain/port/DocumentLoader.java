package es.clavei.coworkrag.domain.port;

import es.clavei.coworkrag.domain.model.Document;

import java.nio.file.Path;

/** Lee un archivo y lo devuelve normalizado. */
public interface DocumentLoader {

    boolean supports(Path path);

    Document load(Path path);
}
