package es.clavei.coworkrag.application;

/** Claves del contexto de la cadena de advisors. */
public final class QueryContextKeys {

    public static final String SETTINGS = "rag.settings";
    public static final String REQUEST_ID = "rag.requestId";
    public static final String SKIP_GATE = "rag.skipGate";
    public static final String REDACTIONS = "rag.redactions";
    public static final String RETRIEVED = "rag.retrieved";
    public static final String GATE_PASSED = "rag.gatePassed";
    public static final String BEST_SIMILARITY = "rag.bestSimilarity";
    public static final String VALID_CITATIONS = "rag.validCitations";
    public static final String DISCARDED_CITATIONS = "rag.discardedCitations";
    public static final String RAW_LLM_ANSWER = "rag.rawLlmAnswer";

    private QueryContextKeys() {
    }
}
