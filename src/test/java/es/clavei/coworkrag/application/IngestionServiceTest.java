package es.clavei.coworkrag.application;

import es.clavei.coworkrag.adapters.chunking.SectionChunker;
import es.clavei.coworkrag.adapters.embedding.ProfileEmbedder;
import es.clavei.coworkrag.adapters.fake.FakeEmbeddingModel;
import es.clavei.coworkrag.adapters.loaders.MarkdownLoader;
import es.clavei.coworkrag.adapters.loaders.PdfLoader;
import es.clavei.coworkrag.domain.error.DocumentLoadException;
import es.clavei.coworkrag.domain.error.ProviderException;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.IndexedDocument;
import es.clavei.coworkrag.domain.model.IngestionReport;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.ChunkStore;
import es.clavei.coworkrag.domain.port.DocumentEmbedder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IngestionServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 1, 1);

    @Test
    void firstRunIndexesTheWholeCorpus(@TempDir Path tempDir) throws IOException {
        Path corpus = copyCorpus(tempDir);
        InMemoryStore store = new InMemoryStore();
        IngestionReport report = service(corpus, store, null).run(false);
        assertThat(report.created()).isEqualTo(13);
        assertThat(report.updated()).isZero();
        assertThat(report.unchanged()).isZero();
        assertThat(report.deleted()).isZero();
        assertThat(report.failed()).isEmpty();
        assertThat(report.chunksWritten()).isEqualTo(67);
        assertThat(report.embeddingsWritten()).isEqualTo(67);
        assertThat(store.chunks.values().stream().mapToInt(List::size).sum()).isEqualTo(67);
    }

    @Test
    void secondRunWithoutChangesDoesNothing(@TempDir Path tempDir) throws IOException {
        Path corpus = copyCorpus(tempDir);
        InMemoryStore store = new InMemoryStore();
        service(corpus, store, null).run(false);
        CountingEmbedder embedder = countingEmbedder(null);
        IngestionReport report = service(corpus, store, embedder).run(false);
        assertThat(report.created()).isZero();
        assertThat(report.updated()).isZero();
        assertThat(report.unchanged()).isEqualTo(13);
        assertThat(report.deleted()).isZero();
        assertThat(report.chunksWritten()).isZero();
        assertThat(report.embeddingsWritten()).isZero();
        assertThat(embedder.embeddedTexts).isZero();
    }

    @Test
    void changedDocumentIsTheOnlyOneReprocessed(@TempDir Path tempDir) throws IOException {
        Path corpus = copyCorpus(tempDir);
        InMemoryStore store = new InMemoryStore();
        service(corpus, store, null).run(false);
        Files.writeString(
                corpus.resolve("02-politica-vacaciones.md"),
                Files.readString(corpus.resolve("02-politica-vacaciones.md")) + "\n## Nueva sección\n\nTexto añadido.\n");
        CountingEmbedder embedder = countingEmbedder(null);
        IngestionReport report = service(corpus, store, embedder).run(false);
        assertThat(report.created()).isZero();
        assertThat(report.updated()).isEqualTo(1);
        assertThat(report.unchanged()).isEqualTo(12);
        assertThat(report.chunksWritten()).isEqualTo(8);
        assertThat(embedder.embeddedTexts).isEqualTo(8);
        assertThat(store.chunks.get("02-politica-vacaciones.md"))
                .anyMatch(chunk -> chunk.sectionPath().endsWith("Nueva sección"));
    }

    @Test
    void removedFileIsDeletedFromTheStore(@TempDir Path tempDir) throws IOException {
        Path corpus = copyCorpus(tempDir);
        InMemoryStore store = new InMemoryStore();
        service(corpus, store, null).run(false);
        Files.delete(corpus.resolve("09-codigo-de-conducta.md"));
        IngestionReport report = service(corpus, store, null).run(false);
        assertThat(report.deleted()).isEqualTo(1);
        assertThat(store.documents).doesNotContainKey("09-codigo-de-conducta.md");
    }

    @Test
    void unreadableFileIsReportedAndTheRestIsIndexed(@TempDir Path tempDir) throws IOException {
        Path corpus = copyCorpus(tempDir);
        Files.write(corpus.resolve("roto.pdf"), "%PDF-1.4 not really a pdf".getBytes());
        IngestionReport report = service(corpus, new InMemoryStore(), null).run(false);
        assertThat(report.created()).isEqualTo(13);
        assertThat(report.failed()).extracting(failed -> failed.path()).containsExactly("roto.pdf");
    }

    @Test
    void previousVersionIsKeptIfTheFileBecomesUnreadable(@TempDir Path tempDir) throws IOException {
        Path corpus = copyCorpus(tempDir);
        InMemoryStore store = new InMemoryStore();
        service(corpus, store, null).run(false);
        Files.write(corpus.resolve("12-politica-licencias-y-permisos.pdf"), "%PDF-1.4 broken".getBytes());
        IngestionReport report = service(corpus, store, null).run(false);
        assertThat(report.failed()).extracting(failed -> failed.path())
                .containsExactly("12-politica-licencias-y-permisos.pdf");
        assertThat(report.deleted()).isZero();
        assertThat(store.documents).containsKey("12-politica-licencias-y-permisos.pdf");
    }

    @Test
    void embeddingFailureOnOneDocumentDoesNotStopTheOthers(@TempDir Path tempDir) throws IOException {
        Path corpus = copyCorpus(tempDir);
        CountingEmbedder embedder = countingEmbedder("Documento: Política de capacitación y desarrollo");
        IngestionReport report = service(corpus, new InMemoryStore(), embedder).run(false);
        assertThat(report.created()).isEqualTo(12);
        assertThat(report.failed()).extracting(failed -> failed.path()).containsExactly("08-politica-capacitacion.md");
    }

    @Test
    void unsupportedFilesAreIgnored(@TempDir Path tempDir) throws IOException {
        Path corpus = copyCorpus(tempDir);
        Files.writeString(corpus.resolve("notas.txt"), "no se indexa");
        IngestionReport report = service(corpus, new InMemoryStore(), null).run(false);
        assertThat(report.created()).isEqualTo(13);
        assertThat(report.failed()).isEmpty();
    }

    @Test
    void forceReprocessesEveryDocument(@TempDir Path tempDir) throws IOException {
        Path corpus = copyCorpus(tempDir);
        InMemoryStore store = new InMemoryStore();
        service(corpus, store, null).run(false);
        IngestionReport report = service(corpus, store, null).run(true);
        assertThat(report.created()).isZero();
        assertThat(report.updated()).isEqualTo(13);
        assertThat(report.unchanged()).isZero();
    }

    @Test
    void onlyTheSupersededPolicyIsObsolete(@TempDir Path tempDir) throws IOException {
        Path corpus = copyCorpus(tempDir);
        InMemoryStore store = new InMemoryStore();
        service(corpus, store, null).run(false);
        List<String> obsolete = store.documents.values().stream()
                .filter(document -> document.status() == DocumentStatus.OBSOLETE)
                .map(Document::docId)
                .sorted()
                .toList();
        assertThat(obsolete).containsExactly("04-politica-trabajo-hibrido-2023.md");
    }

    @Test
    void newVersionMakesTheUnchangedOldOneObsolete(@TempDir Path tempDir) throws IOException {
        Path corpus = copyCorpus(tempDir);
        InMemoryStore store = new InMemoryStore();
        service(corpus, store, null).run(false);
        String newer = Files.readString(corpus.resolve("02-politica-vacaciones.md")).replace("Versión 2.0", "Versión 3.0");
        Files.writeString(corpus.resolve("02b-politica-vacaciones-2027.md"), newer);
        IngestionReport report = service(corpus, store, null).run(false);
        assertThat(report.created()).isEqualTo(1);
        assertThat(store.documents.get("02-politica-vacaciones.md").status()).isEqualTo(DocumentStatus.OBSOLETE);
        assertThat(store.documents.get("02b-politica-vacaciones-2027.md").status()).isEqualTo(DocumentStatus.CURRENT);
    }

    @Test
    void secondRunFillsMissingEmbeddingsWithoutRechunking(@TempDir Path tempDir) throws IOException {
        Path corpus = copyCorpus(tempDir);
        InMemoryStore store = new InMemoryStore();
        service(corpus, store, null).run(false);
        store.forgetEmbeddings("01-bienvenida-y-organizacion.md");
        CountingEmbedder embedder = countingEmbedder(null);
        IngestionReport report = service(corpus, store, embedder).run(false);
        assertThat(report.unchanged()).isEqualTo(13);
        assertThat(report.chunksWritten()).isZero();
        assertThat(report.embeddingsWritten()).isEqualTo(embedder.embeddedTexts);
        assertThat(embedder.embeddedTexts).isPositive();
    }

    @Test
    void missingCorpusFolderRaises(@TempDir Path tempDir) {
        assertThatThrownBy(() -> service(tempDir.resolve("missing"), new InMemoryStore(), null).run(false))
                .isInstanceOf(DocumentLoadException.class)
                .hasMessageContaining("not found");
    }

    private static IngestionService service(Path corpus, InMemoryStore store, DocumentEmbedder embedder) {
        return new IngestionService(
                List.of(new MarkdownLoader(TODAY), new PdfLoader(TODAY)),
                new SectionChunker(500, 50),
                embedder == null ? countingEmbedder(null) : embedder,
                store,
                corpus);
    }

    private static CountingEmbedder countingEmbedder(String failOn) {
        return new CountingEmbedder(new ProfileEmbedder(new FakeEmbeddingModel(32), 32), failOn);
    }

    private static Path copyCorpus(Path tempDir) throws IOException {
        Path folder = tempDir.resolve("docs");
        Files.createDirectories(folder);
        try (Stream<Path> stream = Files.list(Path.of("docs"))) {
            for (Path file : stream.filter(Files::isRegularFile).toList()) {
                Files.copy(file, folder.resolve(file.getFileName()));
            }
        }
        return folder;
    }

    private static final class CountingEmbedder implements DocumentEmbedder {
        private final DocumentEmbedder delegate;
        private final String failOn;
        private int embeddedTexts;

        private CountingEmbedder(DocumentEmbedder delegate, String failOn) {
            this.delegate = delegate;
            this.failOn = failOn;
        }

        @Override
        public List<float[]> embedDocuments(List<String> texts) {
            if (failOn != null && texts.stream().anyMatch(text -> text.contains(failOn))) {
                throw new ProviderException("Gemini unavailable");
            }
            embeddedTexts += texts.size();
            return delegate.embedDocuments(texts);
        }

        @Override
        public float[] embedQuery(String text) {
            return delegate.embedQuery(text);
        }
    }

    private static final class InMemoryStore implements ChunkStore {
        private final Map<String, Document> documents = new LinkedHashMap<>();
        private final Map<String, List<Chunk>> chunks = new HashMap<>();
        private final Set<String> embeddedChunkIds = new HashSet<>();

        @Override
        public Map<String, String> getDocumentHashes() {
            Map<String, String> hashes = new LinkedHashMap<>();
            documents.forEach((id, document) -> hashes.put(id, document.sha256()));
            return hashes;
        }

        @Override
        public int upsertDocument(Document document, List<Chunk> parts, List<float[]> embeddings) {
            documents.put(document.docId(), document);
            chunks.put(document.docId(), List.copyOf(parts));
            parts.forEach(chunk -> embeddedChunkIds.add(chunk.chunkId()));
            return parts.size();
        }

        @Override
        public void setStatus(String docId, DocumentStatus status) {
            Document current = documents.get(docId);
            documents.put(
                    docId,
                    new Document(
                            current.docId(),
                            current.path(),
                            current.title(),
                            current.content(),
                            current.sha256(),
                            current.metadata(),
                            status));
        }

        @Override
        public void deleteDocument(String docId) {
            documents.remove(docId);
            List<Chunk> removed = chunks.remove(docId);
            if (removed != null) {
                removed.forEach(chunk -> embeddedChunkIds.remove(chunk.chunkId()));
            }
        }

        @Override
        public List<RetrievedChunk> searchVector(float[] embedding, int topK, boolean includeObsolete) {
            return List.of();
        }

        @Override
        public List<RetrievedChunk> searchText(String query, int topK, boolean includeObsolete) {
            return List.of();
        }

        @Override
        public List<IndexedDocument> listDocuments() {
            List<IndexedDocument> listed = new ArrayList<>();
            documents.values().forEach(document -> listed.add(new IndexedDocument(
                    document.docId(),
                    document.path(),
                    document.title(),
                    document.sha256(),
                    document.metadata(),
                    document.status())));
            return listed;
        }

        @Override
        public List<Chunk> chunksMissingEmbeddings(String docId) {
            List<Chunk> parts = chunks.getOrDefault(docId, List.of());
            return parts.stream().filter(chunk -> !embeddedChunkIds.contains(chunk.chunkId())).toList();
        }

        @Override
        public int saveEmbeddings(List<Chunk> parts, List<float[]> embeddings) {
            parts.forEach(chunk -> embeddedChunkIds.add(chunk.chunkId()));
            return parts.size();
        }

        private void forgetEmbeddings(String docId) {
            List<Chunk> parts = chunks.getOrDefault(docId, List.of());
            parts.forEach(chunk -> embeddedChunkIds.remove(chunk.chunkId()));
        }
    }
}
