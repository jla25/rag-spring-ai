package es.clavei.coworkrag.rag.advisor;

/** JSON Schema de la salida del modelo, con los nombres de {@code prompts/answer_v*.md}. */
public final class LlmAnswerSchema {

    public static final String JSON = """
            {
              "type": "object",
              "properties": {
                "found": { "type": "boolean" },
                "answer": { "type": "string" },
                "cited_chunk_ids": { "type": "array", "items": { "type": "string" } }
              },
              "required": ["found", "answer", "cited_chunk_ids"]
            }
            """;

    private LlmAnswerSchema() {
    }
}
