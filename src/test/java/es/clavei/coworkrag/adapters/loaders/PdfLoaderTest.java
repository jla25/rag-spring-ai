package es.clavei.coworkrag.adapters.loaders;

import es.clavei.coworkrag.domain.error.DocumentLoadException;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.model.DocumentMetadata;
import es.clavei.coworkrag.domain.model.DocumentStatus;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfLoaderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 1, 1);
    private static final PdfLoader LOADER = new PdfLoader(TODAY);
    private static List<DocumentJson> pdfDocuments;

    @BeforeAll
    static void loadFixture() throws IOException {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .build();
        try (InputStream in = PdfLoaderTest.class.getResourceAsStream("/parity/documents.json")) {
            if (in == null) {
                throw new IllegalStateException("missing /parity/documents.json");
            }
            pdfDocuments = Arrays.stream(mapper.readValue(in.readAllBytes(), DocumentJson[].class))
                    .filter(document -> document.docId.endsWith(".pdf"))
                    .toList();
        }
    }

    static List<DocumentJson> pdfDocuments() {
        return pdfDocuments;
    }

    @Test
    void supportsOnlyPdf() {
        assertThat(LOADER.supports(Path.of("a.pdf"))).isTrue();
        assertThat(LOADER.supports(Path.of("a.PDF"))).isTrue();
        assertThat(LOADER.supports(Path.of("a.md"))).isFalse();
    }

    @ParameterizedTest
    @MethodSource("pdfDocuments")
    void loadedPdfMatchesFixture(DocumentJson expected) {
        Document loaded = LOADER.load(Path.of("docs", expected.docId));
        String path = loaded.path();
        assertThat(path).doesNotContain("\\");
        assertThat(path).endsWith(expected.docId);
        assertThat(loaded.docId()).isEqualTo(expected.docId);
        assertThat(loaded.title()).isEqualTo(expected.title);
        assertThat(loaded.sha256()).isEqualTo(expected.sha256);
        assertThat(loaded.metadata()).isEqualTo(expected.metadata.toMetadata());
        assertThat(loaded.status())
                .isEqualTo(DocumentStatus.valueOf(expected.status.toUpperCase(Locale.ROOT)));
        assertThat(loaded.content()).doesNotContain("Código:");
        assertThat(loaded.content()).isEqualTo(expected.content);
    }

    @Test
    void expensesPdfContainsPythonStrings() {
        String content = LOADER.load(Path.of("docs", "11-politica-gastos-y-viajes.pdf")).content();
        assertThat(content).contains(PdfLoader.pageMarker(1));
        assertThat(content).contains(
                "| Concepto | Límite nacional | Límite internacional |\n| --- | --- | --- |");
        assertThat(content).contains("| Hospedaje por noche | 2,500 MXN | 180 USD |");
        assertThat(content).contains(
                "| Vuelos | Clase turista | Clase turista; ejecutiva solo en vuelos de más de 8 horas |\n");
        assertThat(content).contains("\nNo se reembolsan bebidas alcohólicas");
        assertThat(content).contains(
                "1. Pide factura (CFDI) a nombre de Nubetec para cada gasto. "
                        + "En gastos en el extranjero basta con el recibo o ticket.\n2. Entra al portal Gastos");
    }

    @Test
    void licensesPdfContainsPythonStrings() {
        Document loaded = LOADER.load(Path.of("docs", "12-politica-licencias-y-permisos.pdf"));
        assertThat(loaded.title()).isEqualTo("Política de licencias y permisos");
        String content = loaded.content();
        assertThat(content).contains("\n## Licencias con goce de sueldo\n");
        assertThat(content).doesNotContain("## 1.");
        int first = content.indexOf("1. Entra al portal Gente");
        int second = content.indexOf("2. Adjunta el documento");
        int third = content.indexOf("3. Avisa a tu líder directo.");
        assertThat(first).isGreaterThanOrEqualTo(0);
        assertThat(second).isGreaterThan(first);
        assertThat(third).isGreaterThan(second);
        assertThat(content).contains(
                "| Paternidad | 4 semanas | La ley marca 5 días hábiles; Nubetec otorga 4 semanas. "
                        + "Se pueden tomar en los primeros 6 meses tras el nacimiento o la adopción. |");
        assertThat(content).contains(
                "| Maternidad | 12 semanas | Según ley; Nubetec complementa el salario al 100%. |");
        assertThat(content).contains(
                "| Fallecimiento de familiar directo | 3 días hábiles | Padres, pareja, hijos y hermanos. |");
    }

    @Test
    void onboardingPdfContainsPythonStrings() {
        Document loaded = LOADER.load(Path.of("docs", "13-manual-de-onboarding.pdf"));
        assertThat(loaded.metadata().code()).isNull();
        assertThat(loaded.metadata().version()).isEqualTo("2.4");
        assertThat(loaded.metadata().updatedOn()).isEqualTo(LocalDate.of(2026, 3, 5));
        String content = loaded.content();
        assertThat(content).contains(
                "| Portal Gente | Vacaciones, licencias, recibos de nómina, datos personales |");
        assertThat(content).contains(
                "| Chat corporativo | Comunicación diaria; canales #general, #anuncios e #incidentes |");
        assertThat(content).contains(
                "- Durante los primeros 6 meses no se puede solicitar trabajo 100% remoto, "
                        + "excepto si fuiste contratado como remoto desde el inicio.\n");
        assertThat(content).doesNotContain("•");
    }

    @Test
    void syntheticPdfMatchesPythonLayout(@TempDir Path tempDir) throws IOException {
        Path pdf = syntheticPdf(tempDir.resolve("synthetic.pdf"));
        String content = LOADER.load(pdf).content();
        assertThat(content).contains("\n## 2. Requisitos\n");
        assertThat(content).contains("| Alfa | Primera nota cerrada. |\n");
        assertThat(content).contains("| Beta | Nota de beta que va antes |\n");
    }

    @Test
    void corruptPdfRaisesDocumentLoadException(@TempDir Path tempDir) throws IOException {
        Path broken = tempDir.resolve("broken.pdf");
        Files.write(broken, "%PDF-1.4 this is not a real pdf".getBytes());
        assertThatThrownBy(() -> LOADER.load(broken))
                .isInstanceOf(DocumentLoadException.class)
                .hasMessageContaining("broken.pdf");
    }

    private static Path syntheticPdf(Path path) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            document.addPage(page);
            float height = page.getMediaBox().getHeight();
            PDType1Font helvetica = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font helveticaBold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                show(stream, helvetica, 24, 60, height - 60, "Documento de prueba");
                show(stream, helvetica, 18, 60, height - 90, "2. Requisitos");
                show(stream, helveticaBold, 10.5f, 60, height - 120, "Tipo");
                show(stream, helveticaBold, 10.5f, 300, height - 120, "Notas");
                show(stream, helvetica, 10.5f, 60, height - 140, "Alfa");
                show(stream, helvetica, 10.5f, 300, height - 140, "Primera nota cerrada.");
                show(stream, helvetica, 10.5f, 300, height - 155, "Nota de beta que va antes");
                show(stream, helvetica, 10.5f, 60, height - 165, "Beta");
                show(
                        stream,
                        helvetica,
                        10.5f,
                        60,
                        height - 200,
                        "Un parrafo normal que ocupa casi todo el ancho de la pagina y cierra la tabla.");
            }
            document.save(path.toFile());
        }
        return path;
    }

    private static void show(
            PDPageContentStream stream, PDType1Font font, float size, float x, float y, String text)
            throws IOException {
        stream.beginText();
        stream.setFont(font, size);
        stream.newLineAtOffset(x, y);
        stream.showText(text);
        stream.endText();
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
