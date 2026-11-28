package es.clavei.coworkrag.adapters.loaders;

import es.clavei.coworkrag.domain.error.DocumentLoadException;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.model.DocumentMetadata;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.DocumentStatuses;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MarkdownLoaderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 1, 1);
    private static final MarkdownLoader LOADER = new MarkdownLoader(TODAY);
    private static List<DocumentJson> markdownDocuments;

    @BeforeAll
    static void loadFixture() throws IOException {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .build();
        try (InputStream in = MarkdownLoaderTest.class.getResourceAsStream("/parity/documents.json")) {
            if (in == null) {
                throw new IllegalStateException("missing /parity/documents.json");
            }
            markdownDocuments = Arrays.stream(mapper.readValue(in.readAllBytes(), DocumentJson[].class))
                    .filter(document -> document.docId.endsWith(".md"))
                    .toList();
        }
    }

    static List<DocumentJson> markdownDocuments() {
        return markdownDocuments;
    }

    @Test
    void supportsOnlyMarkdown() {
        assertThat(LOADER.supports(Path.of("a.md"))).isTrue();
        assertThat(LOADER.supports(Path.of("a.MD"))).isTrue();
        assertThat(LOADER.supports(Path.of("a.pdf"))).isFalse();
    }

    @ParameterizedTest
    @MethodSource("markdownDocuments")
    void loadedMarkdownMatchesFixture(DocumentJson expected) {
        Document loaded = LOADER.load(Path.of("docs", expected.docId));
        String path = loaded.path();
        assertThat(path).doesNotContain("\\");
        assertThat(path).endsWith(expected.docId);
        assertThat(loaded.docId()).isEqualTo(expected.docId);
        assertThat(loaded.title()).isEqualTo(expected.title);
        assertThat(loaded.content()).isEqualTo(expected.content);
        assertThat(loaded.sha256()).isEqualTo(expected.sha256);
        assertThat(loaded.metadata()).isEqualTo(expected.metadata.toMetadata());
        assertThat(loaded.status())
                .isEqualTo(DocumentStatus.valueOf(expected.status.toUpperCase(Locale.ROOT)));
    }

    @Test
    void resolveAcrossMatchesFixtureStatuses() {
        List<Document> loaded = markdownDocuments.stream()
                .map(expected -> LOADER.load(Path.of("docs", expected.docId)))
                .toList();
        List<Document> resolved = DocumentStatuses.resolveAcross(loaded);
        Document obsolete = byId(resolved, "04-politica-trabajo-hibrido-2023.md");
        Document current = byId(resolved, "03-politica-trabajo-remoto.md");
        assertThat(obsolete.status()).isEqualTo(DocumentStatus.OBSOLETE);
        assertThat(current.status()).isEqualTo(DocumentStatus.CURRENT);
        for (int index = 0; index < markdownDocuments.size(); index++) {
            DocumentJson expected = markdownDocuments.get(index);
            assertThat(resolved.get(index).status())
                    .isEqualTo(DocumentStatus.valueOf(expected.status.toUpperCase(Locale.ROOT)));
        }
    }

    @Test
    void invalidUtf8RaisesDocumentLoadException(@TempDir Path tempDir) throws IOException {
        Path broken = tempDir.resolve("broken.md");
        Files.write(broken, new byte[] {(byte) 0xff, (byte) 0xfe, '#', ' ', 'T', (byte) 0xed, 't'});
        assertThatThrownBy(() -> LOADER.load(broken))
                .isInstanceOf(DocumentLoadException.class)
                .hasMessageContaining("broken.md");
    }

    @Test
    void emptyMarkdownRaisesDocumentLoadException(@TempDir Path tempDir) throws IOException {
        Path empty = tempDir.resolve("empty.md");
        Files.writeString(empty, "   \n");
        assertThatThrownBy(() -> LOADER.load(empty))
                .isInstanceOf(DocumentLoadException.class)
                .hasMessageContaining("empty.md")
                .hasMessageContaining("no extractable text");
    }

    private static Document byId(List<Document> documents, String docId) {
        return documents.stream()
                .filter(document -> document.docId().equals(docId))
                .findFirst()
                .orElseThrow();
    }

    static final class DocumentJson {
        public String docId;
        public String path;
        public String title;
        public String content;
        public String sha256;
        public MetadataJson metadata;
        public String status;
    }

    static final class MetadataJson {
        public String code;
        public String version;
        public LocalDate validFrom;
        public LocalDate validTo;
        public String replaces;
        public String owner;
        public LocalDate updatedOn;
        public boolean superseded;

        DocumentMetadata toMetadata() {
            return new DocumentMetadata(
                    this.code,
                    this.version,
                    this.validFrom,
                    this.validTo,
                    this.replaces,
                    this.owner,
                    this.updatedOn,
                    this.superseded);
        }
    }
}
