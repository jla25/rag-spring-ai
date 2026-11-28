package es.clavei.coworkrag.domain.model;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentStatusesTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 1, 1);

    @Test
    void higherVersionMakesTheOlderDocumentObsolete() {
        Document older = document("old.md", "RH-POL-011", "1.0", DocumentStatus.CURRENT);
        Document newer = document("new.md", "RH-POL-011", "2.0", DocumentStatus.CURRENT);
        Document other = document("other.md", null, "1.0", DocumentStatus.CURRENT);

        List<Document> resolved = DocumentStatuses.resolveAcross(List.of(older, newer, other));

        assertThat(resolved).hasSize(3);
        assertThat(resolved.get(0).status()).isEqualTo(DocumentStatus.OBSOLETE);
        assertThat(resolved.get(1).status()).isEqualTo(DocumentStatus.CURRENT);
        assertThat(resolved.get(2)).isSameAs(other);
        assertThat(resolved.get(0).metadata()).isEqualTo(older.metadata());
    }

    @Test
    void numericVersionPartsAreComparedAsIntegers() {
        Document oneNine = document("a.md", "X", "1.9", DocumentStatus.CURRENT);
        Document oneTen = document("b.md", "X", "1.10", DocumentStatus.CURRENT);

        List<Document> resolved = DocumentStatuses.resolveAcross(List.of(oneNine, oneTen));

        assertThat(resolved.get(0).status()).isEqualTo(DocumentStatus.OBSOLETE);
        assertThat(resolved.get(1).status()).isEqualTo(DocumentStatus.CURRENT);
    }

    @Test
    void validToEqualToTodayIsCurrent() {
        DocumentMetadata metadata = new DocumentMetadata(null, null, null, TODAY, null, null, null, false);

        assertThat(DocumentStatuses.fromHeader(metadata, TODAY)).isEqualTo(DocumentStatus.CURRENT);
    }

    @Test
    void supersededWinsOverAFutureValidTo() {
        DocumentMetadata metadata =
                new DocumentMetadata(null, null, null, LocalDate.of(2030, 1, 1), null, null, null, true);

        assertThat(DocumentStatuses.fromHeader(metadata, TODAY)).isEqualTo(DocumentStatus.OBSOLETE);
    }

    private static Document document(String id, String code, String version, DocumentStatus status) {
        return new Document(
                id,
                id,
                "t",
                "c",
                "sha",
                new DocumentMetadata(code, version, null, null, null, null, null, false),
                status);
    }
}
