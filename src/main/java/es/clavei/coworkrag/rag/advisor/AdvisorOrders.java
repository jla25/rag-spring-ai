package es.clavei.coworkrag.rag.advisor;

/** {@code getOrder()} menor = más externo. */
public final class AdvisorOrders {

    public static final int PRIVACY = 0;
    public static final int RETRIEVAL = 10;
    public static final int GATE = 20;
    public static final int CITATION = 30;
    public static final int CONTEXT = 40;
    public static final int STRUCTURED_OUTPUT = 50;
    public static final int JSON_FENCE = 55;

    private AdvisorOrders() {
    }
}
