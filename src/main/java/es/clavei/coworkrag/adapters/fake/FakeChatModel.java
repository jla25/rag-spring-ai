package es.clavei.coworkrag.adapters.fake;

import java.util.ArrayList;
import java.util.List;

import reactor.core.publisher.Flux;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/** Respuesta fija. Las respuestas guionizadas llegan con el formato de prompt de la fase 2.2. */
public final class FakeChatModel implements ChatModel {

    private final List<String> prompts = new ArrayList<>();

    private int callCount;

    @Override
    public ChatResponse call(Prompt prompt) {
        this.callCount++;
        this.prompts.add(prompt.getContents());
        return new ChatResponse(List.of(new Generation(new AssistantMessage("fake"))));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        return Flux.just(call(prompt));
    }

    public int callCount() {
        return this.callCount;
    }

    public List<String> prompts() {
        return List.copyOf(this.prompts);
    }
}
