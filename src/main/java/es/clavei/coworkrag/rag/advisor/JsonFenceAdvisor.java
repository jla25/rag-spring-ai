package es.clavei.coworkrag.rag.advisor;

import es.clavei.coworkrag.application.JsonTexts;

import java.util.List;
import java.util.Objects;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

/**
 * Quita el fence Markdown antes de {@code StructuredOutputValidationAdvisor},
 * para no gastar el reintento cuando el JSON es válido.
 */
public final class JsonFenceAdvisor implements CallAdvisor {

    @Override
    public String getName() {
        return "JsonFenceAdvisor";
    }

    @Override
    public int getOrder() {
        return AdvisorOrders.JSON_FENCE;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        ChatClientResponse response = chain.nextCall(request);
        ChatResponse chatResponse = response.chatResponse();
        if (chatResponse == null
                || chatResponse.getResult() == null
                || chatResponse.getResult().getOutput() == null) {
            return response;
        }
        String text = chatResponse.getResult().getOutput().getText();
        String unwrapped = JsonTexts.unwrap(text);
        if (Objects.equals(text, unwrapped) || unwrapped.isEmpty()) {
            return response;
        }
        ChatResponse rewritten =
                new ChatResponse(List.of(new Generation(new AssistantMessage(unwrapped))));
        return response.mutate().chatResponse(rewritten).build();
    }
}
