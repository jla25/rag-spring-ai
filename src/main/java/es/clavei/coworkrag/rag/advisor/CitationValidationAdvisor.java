package es.clavei.coworkrag.rag.advisor;

import es.clavei.coworkrag.application.Citations;
import es.clavei.coworkrag.application.LlmAnswers;
import es.clavei.coworkrag.application.QueryContextKeys;
import es.clavei.coworkrag.domain.error.InvalidLlmOutputException;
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

/** Descarta citas que no se recuperaron. Sin citas válidas, {@code found=false}. */
public final class CitationValidationAdvisor implements CallAdvisor {

    @Override
    public String getName() {
        return "CitationValidationAdvisor";
    }

    @Override
    public int getOrder() {
        return AdvisorOrders.CITATION;
    }

    @Override
    @SuppressWarnings("unchecked")
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        String requestId = (String) request.context().get(QueryContextKeys.REQUEST_ID);
        ChatClientResponse response = chain.nextCall(request);
        Map<String, Object> fields = new LinkedHashMap<>();
        long start = System.nanoTime();
        try {
            ChatResponse chatResponse = response.chatResponse();
            if (chatResponse == null
                    || chatResponse.getResult() == null
                    || chatResponse.getResult().getOutput() == null
                    || chatResponse.getResult().getOutput().getText() == null) {
                throw new InvalidLlmOutputException("invalid LLM output");
            }
            LlmAnswer reply = LlmAnswers.parse(chatResponse.getResult().getOutput().getText());
            List<RetrievedChunk> chunks = (List<RetrievedChunk>) request.context().get(QueryContextKeys.RETRIEVED);
            if (chunks == null) {
                chunks = List.of();
            }
            Citations.Result citations = Citations.validate(reply.citedChunkIds(), chunks);
            boolean found = reply.found() && !citations.valid().isEmpty();
            fields.put("valid_citations", citations.valid());
            fields.put("discarded_citations", citations.discarded());
            fields.put("found", found);
            LlmAnswer validated = found
                    ? new LlmAnswer(true, reply.answer(), citations.valid())
                    : new LlmAnswer(false, "", List.of());
            ChatResponse rewritten =
                    new ChatResponse(List.of(new Generation(new AssistantMessage(LlmAnswers.toJson(validated)))));
            AdvisorStepLog.info(requestId, "validate", fields, start);
            return response.mutate()
                    .chatResponse(rewritten)
                    .context(QueryContextKeys.RAW_LLM_ANSWER, reply)
                    .context(QueryContextKeys.VALID_CITATIONS, citations.valid())
                    .context(QueryContextKeys.DISCARDED_CITATIONS, citations.discarded())
                    .build();
        }
        catch (RuntimeException exception) {
            throw AdvisorStepLog.error(requestId, "validate", fields, start, exception);
        }
    }
}
