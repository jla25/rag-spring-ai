package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.error.DocumentLoadException;
import es.clavei.coworkrag.domain.error.ProviderException;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.DocumentStatuses;
import es.clavei.coworkrag.domain.model.FailedDocument;
import es.clavei.coworkrag.domain.model.IndexedDocument;
import es.clavei.coworkrag.domain.model.IngestionReport;
import es.clavei.coworkrag.domain.port.ChunkStore;
import es.clavei.coworkrag.domain.port.Chunker;
import es.clavei.coworkrag.domain.port.DocumentEmbedder;
import es.clavei.coworkrag.domain.port.DocumentLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Indexa la carpeta del corpus: carga, estado, troceado, embeddings y almacén. */
public final class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final List<DocumentLoader> loaders;
    private final Chunker chunker;
    private final DocumentEmbedder embedder;
    private final ChunkStore store;
    private final Path docsPath;
    private final ReentrantLock lock = new ReentrantLock();

    public IngestionService(
            List<DocumentLoader> loaders,
            Chunker chunker,
            DocumentEmbedder embedder,
            ChunkStore store,
            Path docsPath) {
        this.loaders = List.copyOf(loaders);
        this.chunker = chunker;
        this.embedder = embedder;
        this.store = store;
        this.docsPath = docsPath;
    }

    public IngestionReport run(boolean force) {
        lock.lock();
        try {
            return doRun(force);
        } finally {
            lock.unlock();
        }
    }

    public List<IndexedDocument> listDocuments(DocumentStatus filter) {
        List<IndexedDocument> documents = store.listDocuments();
        if (filter == null) {
            return documents;
        }
        return documents.stream().filter(document -> document.status() == filter).toList();
    }

    private IngestionReport doRun(boolean force) {
        long started = System.nanoTime();
        List<FailedDocument> failed = new ArrayList<>();
        List<Path> files = supportedFiles();
        List<Document> loaded = new ArrayList<>();
        for (Path path : files) {
            try {
                loaded.add(loaderFor(path).load(path));
            } catch (DocumentLoadException exception) {
                log.warn("ingest.load_failed path={} error={}", path.getFileName(), exception.getMessage());
                failed.add(new FailedDocument(path.getFileName().toString(), exception.getMessage()));
            }
        }
        List<Document> documents = DocumentStatuses.resolveAcross(loaded);
        Map<String, String> stored = store.getDocumentHashes();
        int created = 0;
        int updated = 0;
        int unchanged = 0;
        int chunksWritten = 0;
        int embeddingsWritten = 0;
        for (Document document : documents) {
            String previous = stored.get(document.docId());
            if (previous != null && previous.equals(document.sha256()) && !force) {
                store.setStatus(document.docId(), document.status());
                List<Chunk> missing = store.chunksMissingEmbeddings(document.docId());
                if (!missing.isEmpty()) {
                    List<String> texts = missing.stream().map(Chunk::text).toList();
                    embeddingsWritten += store.saveEmbeddings(missing, embedder.embedDocuments(texts));
                }
                unchanged++;
                continue;
            }
            try {
                List<Chunk> chunks = chunker.split(document);
                List<float[]> vectors = embedder.embedDocuments(chunks.stream().map(Chunk::text).toList());
                int written = store.upsertDocument(document, chunks, vectors);
                chunksWritten += written;
                embeddingsWritten += written;
            } catch (ProviderException exception) {
                log.warn("ingest.index_failed doc={} error={}", document.docId(), exception.getMessage());
                failed.add(new FailedDocument(document.docId(), exception.getMessage()));
                continue;
            }
            if (previous == null) {
                created++;
            } else {
                updated++;
            }
        }
        Set<String> present = new HashSet<>();
        for (Path path : files) {
            present.add(path.getFileName().toString());
        }
        int deleted = 0;
        List<String> stale = stored.keySet().stream().sorted().toList();
        for (String docId : stale) {
            if (!present.contains(docId)) {
                store.deleteDocument(docId);
                deleted++;
            }
        }
        int durationMs = (int) ((System.nanoTime() - started) / 1_000_000L);
        log.info(
                "ingest.done created={} updated={} unchanged={} deleted={} chunksWritten={} embeddingsWritten={} durationMs={}",
                created,
                updated,
                unchanged,
                deleted,
                chunksWritten,
                embeddingsWritten,
                durationMs);
        return new IngestionReport(
                created, updated, unchanged, deleted, failed, chunksWritten, embeddingsWritten, durationMs);
    }

    private List<Path> supportedFiles() {
        if (!Files.isDirectory(docsPath)) {
            throw new DocumentLoadException("Corpus folder not found: " + docsPath);
        }
        try (Stream<Path> stream = Files.list(docsPath)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(path -> loaders.stream().anyMatch(loader -> loader.supports(path)))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        } catch (java.io.IOException exception) {
            throw new DocumentLoadException("Corpus folder not found: " + docsPath, exception);
        }
    }

    private DocumentLoader loaderFor(Path path) {
        return loaders.stream()
                .filter(loader -> loader.supports(path))
                .findFirst()
                .orElseThrow(() -> new DocumentLoadException("no loader for " + path));
    }
}
