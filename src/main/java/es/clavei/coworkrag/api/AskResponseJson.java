package es.clavei.coworkrag.api;

import es.clavei.coworkrag.domain.model.Answer;
import es.clavei.coworkrag.domain.model.Source;

import java.util.List;
import java.util.Locale;

/** Respuesta de {@code POST /ask} en snake_case. */
public record AskResponseJson(
        String requestId,
        boolean found,
        String answer,
        List<SourceJson> sources,
        List<String> redactions) {

    static AskResponseJson from(Answer answer) {
        return new AskResponseJson(
                answer.requestId(),
                answer.found(),
                answer.answer(),
                answer.sources().stream().map(SourceJson::from).toList(),
                answer.redactions());
    }

    public record SourceJson(
            String docId,
            String title,
            String section,
            Integer page,
            String chunkId,
            String snippet,
            String status) {

        static SourceJson from(Source source) {
            return new SourceJson(
                    source.docId(),
                    source.title(),
                    source.section(),
                    source.page(),
                    source.chunkId(),
                    source.snippet(),
                    source.status().name().toLowerCase(Locale.ROOT));
        }
    }
}
