package es.clavei.coworkrag.rag.advisor;

import es.clavei.coworkrag.application.QueryContextKeys;
import es.clavei.coworkrag.application.RagRuntimeSettings;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.ChunkRetriever;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;

/** Recupera los {@code top-k} fragmentos de la pregunta ya enmascarada. */
public final class RetrievalAdvisor implements CallAdvisor {

    private final ChunkRetriever vectorRetriever;
    private final ChunkRetriever hybridRetriever;

    public RetrievalAdvisor(ChunkRetriever vectorRetriever, ChunkRetriever hybridRetriever) {
        this.vectorRetriever = vectorRetriever;
        this.hybridRetriever = hybridRetriever;
    }

    @Override
    public String getName() {
        return "RetrievalAdvisor";
    }

    @Override
    public int getOrder() {
        return AdvisorOrders.RETRIEVAL;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        String requestId = (String) request.context().get(QueryContextKeys.REQUEST_ID);
        RagRuntimeSettings settings = (RagRuntimeSettings) request.context().get(QueryContextKeys.SETTINGS);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("top_k", settings.topK());
        long start = System.nanoTime();
        ChatClientRequest next;
        try {
            String question = request.prompt().getUserMessage().getText();
            ChunkRetriever retriever = "hybrid".equals(settings.mode()) ? this.hybridRetriever : this.vectorRetriever;
            List<RetrievedChunk> chunks = retriever.retrieve(question, settings.topK());
            fields.put("chunks", chunkLogs(chunks));
            next = request.mutate().context(QueryContextKeys.RETRIEVED, chunks).build();
            AdvisorStepLog.info(requestId, "retrieve", fields, start);
        }
        catch (RuntimeException exception) {
            throw AdvisorStepLog.error(requestId, "retrieve", fields, start, exception);
        }
        return chain.nextCall(next);
    }

    private static List<Map<String, Object>> chunkLogs(List<RetrievedChunk> chunks) {
        List<Map<String, Object>> lines = new ArrayList<>(chunks.size());
        for (RetrievedChunk chunk : chunks) {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("chunk_id", chunk.chunk().chunkId());
            line.put("doc_id", chunk.chunk().docId());
            line.put("vector_score", round4(chunk.vectorScore()));
            line.put("text_rank", chunk.textRank());
            line.put("fused_score", round4(chunk.fusedScore()));
            lines.add(line);
        }
        return lines;
    }

    private static Double round4(Double value) {
        return value == null ? null : Math.round(value * 10_000.0) / 10_000.0;
    }

    private static double round4(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }
}
