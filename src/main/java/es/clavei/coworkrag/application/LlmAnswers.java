package es.clavei.coworkrag.application;

import es.clavei.coworkrag.domain.error.InvalidLlmOutputException;
import es.clavei.coworkrag.domain.model.LlmAnswer;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

/** JSON snake_case {@code {found, answer, cited_chunk_ids}} ↔ {@link LlmAnswer}. */
public final class LlmAnswers {

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .build();

    private LlmAnswers() {
    }

    public static LlmAnswer parse(String text) {
        try {
            LlmAnswer answer = MAPPER.readValue(JsonTexts.unwrap(text), LlmAnswer.class);
            if (answer == null || answer.citedChunkIds() == null || answer.answer() == null) {
                throw new InvalidLlmOutputException("invalid LLM output");
            }
            return answer;
        }
        catch (InvalidLlmOutputException exception) {
            throw exception;
        }
        catch (RuntimeException exception) {
            throw new InvalidLlmOutputException("invalid LLM output", exception);
        }
    }

    public static String toJson(LlmAnswer answer) {
        return MAPPER.writeValueAsString(answer);
    }
}
