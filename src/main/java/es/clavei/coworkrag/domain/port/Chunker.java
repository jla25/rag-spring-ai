package es.clavei.coworkrag.domain.port;

import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.Document;

import java.util.List;

/** Trocea un documento ya normalizado. */
public interface Chunker {

    List<Chunk> split(Document document);
}
