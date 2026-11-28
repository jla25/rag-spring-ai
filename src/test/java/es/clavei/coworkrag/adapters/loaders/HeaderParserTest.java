package es.clavei.coworkrag.adapters.loaders;

import es.clavei.coworkrag.domain.model.DocumentMetadata;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.DocumentStatuses;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class HeaderParserTest {

    private static HeaderCases cases;

    @BeforeAll
    static void loadFixture() throws IOException {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .build();
        try (InputStream in = HeaderParserTest.class.getResourceAsStream("/parity/header-cases.json")) {
            if (in == null) {
                throw new IllegalStateException("missing /parity/header-cases.json");
            }
            cases = mapper.readValue(in.readAllBytes(), HeaderCases.class);
        }
    }

    @Test
    void parseLineMatchesFixture() {
        assertThat(HeaderParser.parseLine(cases.parse.line)).isEqualTo(cases.parse.metadata.toMetadata());
    }

    @Test
    void splitMatchesFixture() {
        HeaderParser.HeaderSplit split = HeaderParser.split(cases.split.content);
        assertThat(split.metadata()).isEqualTo(cases.split.metadata.toMetadata());
        assertThat(split.remaining()).isEqualTo(cases.split.remaining);
    }

    @Test
    void fromHeaderMatchesFixtureStatuses() {
        for (StatusCase statusCase : cases.status) {
            DocumentStatus expected =
                    DocumentStatus.valueOf(statusCase.status.toUpperCase(Locale.ROOT));
            assertThat(DocumentStatuses.fromHeader(statusCase.metadata.toMetadata(), statusCase.today))
                    .isEqualTo(expected);
        }
    }

    private static final class HeaderCases {
        public ParseCase parse;
        public SplitCase split;
        public List<StatusCase> status;
    }

    private static final class ParseCase {
        public String line;
        public MetadataJson metadata;
    }

    private static final class SplitCase {
        public String content;
        public MetadataJson metadata;
        public String remaining;
    }

    private static final class StatusCase {
        public MetadataJson metadata;
        public LocalDate today;
        public String status;
    }

    private static final class MetadataJson {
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
