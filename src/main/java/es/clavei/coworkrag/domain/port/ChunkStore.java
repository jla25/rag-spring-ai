package es.clavei.coworkrag.domain.port;

import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.IndexedDocument;
import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.List;
import java.util.Map;

/** Registro de documentos y fragmentos. La implementación llega con el almacén. */
public interface ChunkStore {

    Map<String, String> getDocumentHashes();

    int upsertDocument(Document document, List<Chunk> chunks, List<float[]> embeddings);

    void setStatus(String docId, DocumentStatus status);

    void deleteDocument(String docId);

    List<RetrievedChunk> searchVector(float[] embedding, int topK, boolean includeObsolete);

    List<RetrievedChunk> searchText(String query, int topK, boolean includeObsolete);

    List<IndexedDocument> listDocuments();

    List<Chunk> chunksMissingEmbeddings(String docId);

    int saveEmbeddings(List<Chunk> chunks, List<float[]> embeddings);
}
