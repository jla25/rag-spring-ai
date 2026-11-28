package es.clavei.coworkrag.adapters.fake;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import reactor.core.publisher.Flux;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import tools.jackson.databind.json.JsonMapper;

/**
 * Doble del modelo de chat. Con guion, devuelve o lanza lo que se le pide; sin guion, cita el
 * primer {@code [chunk_id: …]} del prompt.
 */
public final class FakeChatModel implements ChatModel {

    private static final Pattern CHUNK_MARKER = Pattern.compile("^\\[chunk_id: (\\S+)\\]$", Pattern.MULTILINE);
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final boolean scripted;
    private final Deque<Object> replies;
    private final List<String> prompts = new ArrayList<>();

    private int callCount;

    public FakeChatModel() {
        this.scripted = false;
        this.replies = new ArrayDeque<>();
    }

    public FakeChatModel(List<?> replies) {
        this.scripted = true;
        this.replies = new ArrayDeque<>(replies);
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        this.callCount++;
        this.prompts.add(prompt.getContents());
        String text = nextText(prompt.getContents());
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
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

    private String nextText(String prompt) {
        if (this.scripted) {
            if (this.replies.isEmpty()) {
                throw new IllegalStateException("FakeChatModel has no scripted replies left");
            }
            Object reply = this.replies.removeFirst();
            if (reply instanceof RuntimeException exception) {
                throw exception;
            }
            if (reply instanceof String text) {
                return text;
            }
            if (reply instanceof Map<?, ?> map) {
                return MAPPER.writeValueAsString(map);
            }
            throw new IllegalArgumentException("Unsupported fake reply: " + reply);
        }
        Matcher matcher = CHUNK_MARKER.matcher(prompt);
        List<String> chunkIds = new ArrayList<>();
        while (matcher.find()) {
            chunkIds.add(matcher.group(1));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        if (chunkIds.isEmpty()) {
            body.put("found", false);
            body.put("answer", "");
            body.put("cited_chunk_ids", List.of());
        }
        else {
            String first = chunkIds.getFirst();
            body.put("found", true);
            body.put("answer", "Respuesta simulada basada en " + first + ".");
            body.put("cited_chunk_ids", List.of(first));
        }
        return MAPPER.writeValueAsString(body);
    }
}
