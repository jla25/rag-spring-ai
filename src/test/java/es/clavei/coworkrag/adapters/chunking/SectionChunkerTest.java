package es.clavei.coworkrag.adapters.chunking;

import es.clavei.coworkrag.adapters.loaders.MarkdownLoader;
import es.clavei.coworkrag.adapters.loaders.PdfLoader;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.model.DocumentMetadata;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.DocumentStatuses;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import static es.clavei.coworkrag.adapters.chunking.SectionChunker.estimateTokens;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SectionChunkerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 1, 1);
    private static final MarkdownLoader MARKDOWN = new MarkdownLoader(TODAY);
    private static final PdfLoader PDF = new PdfLoader(TODAY);
    private static final SectionChunker CHUNKER = new SectionChunker(500, 50);

    private static List<ChunkJson> expectedChunks;

    @BeforeAll
    static void loadFixture() throws IOException {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .build();
        try (InputStream in = SectionChunkerTest.class.getResourceAsStream("/parity/chunks.json")) {
            if (in == null) {
                throw new IllegalStateException("missing /parity/chunks.json");
            }
            expectedChunks = Arrays.asList(mapper.readValue(in.readAllBytes(), ChunkJson[].class));
        }
    }

    @Test
    void oneChunkPerSectionWithItsPath() {
        List<Chunk> chunks = CHUNKER.split(load("02-politica-vacaciones.md"));
        assertThat(chunks).hasSize(7);
        assertThat(paths(chunks)).contains("Política de vacaciones > Días de vacaciones por antigüedad");
    }

    @Test
    void chunkIdsAreDeterministicAndSequential() {
        Document document = load("02-politica-vacaciones.md");
        List<Chunk> first = CHUNKER.split(document);
        List<Chunk> second = CHUNKER.split(document);
        List<String> ids = new ArrayList<>();
        for (int index = 0; index < first.size(); index++) {
            ids.add("02-politica-vacaciones.md#" + index);
        }
        assertThat(first.stream().map(Chunk::chunkId).toList()).isEqualTo(ids);
        assertThat(first).isEqualTo(second);
    }

    @Test
    void tablesAreNeverSplit() {
        Chunk table = CHUNKER.split(load("02-politica-vacaciones.md")).stream()
                .filter(chunk -> chunk.sectionPath().endsWith("Días de vacaciones por antigüedad"))
                .findFirst()
                .orElseThrow();
        assertThat(table.text()).contains("| Años cumplidos | Días por ley | Días Nubetec |");
        assertThat(table.text()).contains("| 11 a 15 | 24 | 26 |");
    }

    @Test
    void contextLineHasDocumentCodeVersionAndOwner() {
        Chunk chunk = CHUNKER.split(load("02-politica-vacaciones.md")).get(0);
        assertThat(chunk.text()).startsWith(
                "Documento: Política de vacaciones · RH-POL-004 v2.0 · Responsable: Recursos Humanos\nSección: ");
    }

    @Test
    void obsoleteDocumentIsFlaggedInEveryChunk() {
        List<Chunk> chunks = CHUNKER.split(load("04-politica-trabajo-hibrido-2023.md"));
        assertThat(chunks).isNotEmpty();
        assertThat(chunks).allMatch(chunk -> chunk.text().contains("OBSOLETO"));
    }

    @Test
    void documentWithoutCodeOrVersionHasShortContext() {
        Chunk chunk = CHUNKER.split(load("07-faq-nomina-y-prestaciones.md")).get(0);
        assertThat(chunk.text()).startsWith(
                "Documento: Preguntas frecuentes: nómina y prestaciones · Responsable: Recursos Humanos\n");
    }

    @Test
    void pdfChunksKeepPageAndDropMarkers() {
        List<Chunk> chunks = CHUNKER.split(load("12-politica-licencias-y-permisos.pdf"));
        assertThat(chunks).isNotEmpty();
        assertThat(chunks).allMatch(chunk -> Integer.valueOf(1).equals(chunk.page()));
        assertThat(chunks).allMatch(chunk -> !chunk.text().contains("<!-- page"));
    }

    @Test
    void onboardingTableRowStaysInItsSection() {
        Chunk tools = CHUNKER.split(load("13-manual-de-onboarding.pdf")).stream()
                .filter(chunk -> chunk.sectionPath().equals("Manual de onboarding > Herramientas principales"))
                .findFirst()
                .orElseThrow();
        assertThat(tools.text()).contains(
                "| Chat corporativo | Comunicación diaria; canales #general, #anuncios e #incidentes |");
    }

    @Test
    void hashtagAtLineStartIsNotAHeading() {
        List<Chunk> chunks = CHUNKER.split(
                synthetic("# Doc\n\n## Canales\n\n#incidentes es el canal de guardia.\n"));
        assertThat(paths(chunks)).containsExactly("Doc > Canales");
        assertThat(chunks.get(0).text()).contains("#incidentes es el canal de guardia.");
    }

    @Test
    void nestedHeadingsBuildThePath() {
        String content = "# Doc\n\n## A\n\ntexto a\n\n### A1\n\ntexto a1\n\n## B\n\ntexto b\n";
        assertThat(paths(CHUNKER.split(synthetic(content))))
                .containsExactly("Doc > A", "Doc > A > A1", "Doc > B");
    }

    @Test
    void headingWithoutTextCreatesNoChunk() {
        String content = "# Doc\n\n## Vacía\n\n## Llena\n\ntexto\n";
        assertThat(paths(CHUNKER.split(synthetic(content)))).containsExactly("Doc > Llena");
    }

    @Test
    void longSectionIsSplitBetweenParagraphsWithOverlap() {
        SectionChunker chunker = new SectionChunker(80, 10);
        List<String> paragraphs = new ArrayList<>();
        for (int paragraph = 0; paragraph < 4; paragraph++) {
            List<String> words = new ArrayList<>();
            for (int index = 0; index < 20; index++) {
                words.add("palabra" + paragraph + "_" + index);
            }
            paragraphs.add(String.join(" ", words));
        }
        List<Chunk> chunks = chunker.split(
                synthetic("# Doc\n\n## Larga\n\n" + String.join("\n\n", paragraphs) + "\n"));
        assertThat(chunks.size()).isGreaterThan(1);
        assertThat(paths(chunks)).containsOnly("Doc > Larga");
        assertThat(chunks).allMatch(chunk -> estimateTokens(chunk.text()) <= 80);
        assertThat(chunks.get(1).text()).contains("\n\n… ");
        for (String paragraph : paragraphs) {
            assertThat(chunks.stream().anyMatch(chunk -> chunk.text().contains(paragraph))).isTrue();
        }
    }

    @Test
    void listItemsAreNeverCut() {
        SectionChunker chunker = new SectionChunker(80, 10);
        List<String> items = new ArrayList<>();
        for (int number = 0; number < 6; number++) {
            List<String> details = new ArrayList<>();
            for (int index = 0; index < 12; index++) {
                details.add("detalle" + number + "_" + index);
            }
            items.add("- elemento " + number + ": " + String.join(" ", details));
        }
        List<Chunk> chunks = chunker.split(
                synthetic("# Doc\n\n## Lista\n\n" + String.join("\n", items) + "\n"));
        assertThat(chunks.size()).isGreaterThan(1);
        for (String item : items) {
            assertThat(chunks.stream().anyMatch(chunk -> chunk.text().contains(item))).isTrue();
        }
    }

    @Test
    void tableLargerThanLimitIsSplitByRowsRepeatingHeader() {
        SectionChunker chunker = new SectionChunker(80, 10);
        String header = "| Concepto | Valor |\n| --- | --- |";
        List<String> rows = new ArrayList<>();
        for (int number = 0; number < 30; number++) {
            rows.add("| concepto " + number + " | " + (number * 100) + " MXN |");
        }
        List<Chunk> chunks = chunker.split(
                synthetic("# Doc\n\n## Tabla\n\n" + header + "\n" + String.join("\n", rows) + "\n"));
        assertThat(chunks.size()).isGreaterThan(1);
        assertThat(chunks).allMatch(chunk -> chunk.text().contains(header));
        for (String row : rows) {
            long appearances = chunks.stream().filter(chunk -> chunk.text().contains(row)).count();
            assertThat(appearances).isEqualTo(1);
        }
    }

    @Test
    void overlapMustBeSmallerThanMax() {
        assertThatThrownBy(() -> new SectionChunker(100, 100))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("overlap_tokens must be smaller than max_tokens");
    }

    @Test
    void wholeCorpusMatchesFixture() throws IOException {
        List<String> names;
        try (Stream<Path> stream = Files.list(Path.of("docs"))) {
            names = stream.map(path -> path.getFileName().toString()).sorted().toList();
        }
        List<Document> loaded = names.stream().map(SectionChunkerTest::load).toList();
        List<Document> resolved = DocumentStatuses.resolveAcross(loaded);
        List<Chunk> chunks = resolved.stream()
                .flatMap(document -> CHUNKER.split(document).stream())
                .toList();
        assertThat(names).hasSize(13);
        assertThat(chunks).hasSize(67);
        assertThat(chunks).allMatch(chunk -> estimateTokens(chunk.text()) <= 500);
        assertThat(expectedChunks).hasSize(67);
        for (int index = 0; index < expectedChunks.size(); index++) {
            ChunkJson expected = expectedChunks.get(index);
            Chunk actual = chunks.get(index);
            assertThat(actual.chunkId()).isEqualTo(expected.chunkId);
            assertThat(actual.docId()).isEqualTo(expected.docId);
            assertThat(actual.chunkIndex()).isEqualTo(expected.chunkIndex);
            assertThat(actual.sectionPath()).isEqualTo(expected.sectionPath);
            assertThat(actual.page()).isEqualTo(expected.page);
            assertThat(actual.text()).isEqualTo(expected.text);
        }
    }

    private static Document load(String name) {
        Path path = Path.of("docs", name);
        if (name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            return PDF.load(path);
        }
        return MARKDOWN.load(path);
    }

    private static Document synthetic(String content) {
        return new Document(
                "sintetico.md",
                "docs/sintetico.md",
                "Doc",
                content,
                "x",
                new DocumentMetadata(null, null, null, null, null, "Equipo", null, false),
                DocumentStatus.CURRENT);
    }

    private static List<String> paths(List<Chunk> chunks) {
        return chunks.stream().map(Chunk::sectionPath).toList();
    }

    static final class ChunkJson {
        public String chunkId;
        public String docId;
        public int chunkIndex;
        public String sectionPath;
        public Integer page;
        public String text;
    }
}
