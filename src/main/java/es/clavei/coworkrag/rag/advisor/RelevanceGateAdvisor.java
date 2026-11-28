package es.clavei.coworkrag.rag.advisor;

import es.clavei.coworkrag.application.LlmAnswers;
import es.clavei.coworkrag.application.QueryContextKeys;
import es.clavei.coworkrag.application.RagRuntimeSettings;
import es.clavei.coworkrag.application.Relevance;
import es.clavei.coworkrag.domain.model.LlmAnswer;
import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

/** Si el mejor coseno no llega al umbral, no se llama al modelo. */
public final class RelevanceGateAdvisor implements CallAdvisor {

    @Override
    public String getName() {
        return "RelevanceGateAdvisor";
    }

    @Override
    public int getOrder() {
        return AdvisorOrders.GATE;
    }

    @Override
    @SuppressWarnings("unchecked")
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        String requestId = (String) request.context().get(QueryContextKeys.REQUEST_ID);
        RagRuntimeSettings settings = (RagRuntimeSettings) request.context().get(QueryContextKeys.SETTINGS);
        boolean skipGate = Boolean.TRUE.equals(request.context().get(QueryContextKeys.SKIP_GATE));
        List<RetrievedChunk> chunks = (List<RetrievedChunk>) request.context().get(QueryContextKeys.RETRIEVED);
        if (chunks == null) {
            chunks = List.of();
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("threshold", settings.similarityThreshold());
        long start = System.nanoTime();
        boolean passed;
        ChatClientRequest next;
        try {
            Double best = Relevance.bestSimilarity(chunks);
            passed = settings.similarityThreshold() != null
                    && Relevance.passes(chunks, settings.similarityThreshold());
            fields.put("best_similarity", best == null ? null : Math.round(best * 10_000.0) / 10_000.0);
            fields.put("passed", passed);
            if (!passed) {
                fields.put("found", false);
            }
            next = request.mutate()
                    .context(QueryContextKeys.GATE_PASSED, passed)
                    .context(QueryContextKeys.BEST_SIMILARITY, best)
                    .build();
            AdvisorStepLog.info(requestId, "gate", fields, start);
        }
        catch (RuntimeException exception) {
            throw AdvisorStepLog.error(requestId, "gate", fields, start, exception);
        }
        if (!passed && !skipGate) {
            String json = LlmAnswers.toJson(new LlmAnswer(false, "", List.of()));
            return ChatClientResponse.builder()
                    .chatResponse(new ChatResponse(List.of(new Generation(new AssistantMessage(json)))))
                    .context(next.context())
                    .build();
        }
        return chain.nextCall(next);
    }
}
