package es.clavei.coworkrag.rag.advisor;

import es.clavei.coworkrag.application.LlmAnswers;
import es.clavei.coworkrag.application.Prompting;
import es.clavei.coworkrag.application.QueryContextKeys;
import es.clavei.coworkrag.application.RagRuntimeSettings;
import es.clavei.coworkrag.domain.model.LlmAnswer;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.PromptRepository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.model.ChatResponse;

/** Aplica {@code answer_<versión>.md} con los fragmentos y la pregunta. */
public final class ContextAugmentationAdvisor implements CallAdvisor {

    private final PromptRepository prompts;

    public ContextAugmentationAdvisor(PromptRepository prompts) {
        this.prompts = prompts;
    }

    @Override
    public String getName() {
        return "ContextAugmentationAdvisor";
    }

    @Override
    public int getOrder() {
        return AdvisorOrders.CONTEXT;
    }

    @Override
    @SuppressWarnings("unchecked")
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        String requestId = (String) request.context().get(QueryContextKeys.REQUEST_ID);
        RagRuntimeSettings settings = (RagRuntimeSettings) request.context().get(QueryContextKeys.SETTINGS);
        List<RetrievedChunk> chunks = (List<RetrievedChunk>) request.context().get(QueryContextKeys.RETRIEVED);
        if (chunks == null) {
            chunks = List.of();
        }
        String question = request.prompt().getUserMessage().getText();
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("prompt_version", settings.promptVersion());
        long start = System.nanoTime();
        try {
            String template = this.prompts.get("answer", settings.promptVersion());
            String prompt = Prompting.buildAnswerPrompt(template, question, chunks);
            ChatClientRequest next = request.mutate().prompt(request.prompt().augmentUserMessage(prompt)).build();
            ChatClientResponse response = chain.nextCall(next);
            LlmAnswer reply = rawAnswer(response);
            if (reply != null) {
                fields.put("llm_found", reply.found());
                fields.put("cited", reply.citedChunkIds());
            }
            AdvisorStepLog.info(requestId, "llm", fields, start);
            return response;
        }
        catch (RuntimeException exception) {
            throw AdvisorStepLog.error(requestId, "llm", fields, start, exception);
        }
    }

    private static LlmAnswer rawAnswer(ChatClientResponse response) {
        ChatResponse chatResponse = response.chatResponse();
        if (chatResponse == null || chatResponse.getResult() == null || chatResponse.getResult().getOutput() == null) {
            return null;
        }
        String text = chatResponse.getResult().getOutput().getText();
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LlmAnswers.parse(text);
        }
        catch (RuntimeException ignored) {
            return null;
        }
    }
}
