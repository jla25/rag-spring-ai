package es.clavei.coworkrag.rag.advisor;

import es.clavei.coworkrag.application.QueryContextKeys;
import es.clavei.coworkrag.domain.model.RedactionResult;
import es.clavei.coworkrag.domain.port.PrivacyGuard;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;

/** Primer paso: enmascara la pregunta. A partir de aquí solo viaja el texto enmascarado. */
public final class PrivacyAdvisor implements CallAdvisor {

    private final PrivacyGuard privacy;
    private final boolean logQuestion;

    public PrivacyAdvisor(PrivacyGuard privacy, boolean logQuestion) {
        this.privacy = privacy;
        this.logQuestion = logQuestion;
    }

    @Override
    public String getName() {
        return "PrivacyAdvisor";
    }

    @Override
    public int getOrder() {
        return AdvisorOrders.PRIVACY;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        String requestId = (String) request.context().get(QueryContextKeys.REQUEST_ID);
        String question = request.prompt().getUserMessage().getText();
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("question_chars", question == null ? 0 : question.length());
        long start = System.nanoTime();
        ChatClientRequest next;
        try {
            RedactionResult masked = this.privacy.redact(question);
            fields.put("redactions", masked.redactions());
            if (this.logQuestion) {
                fields.put("question", masked.text());
            }
            next = request.mutate()
                    .prompt(request.prompt().augmentUserMessage(masked.text()))
                    .context(QueryContextKeys.REDACTIONS, masked.redactions())
                    .build();
            AdvisorStepLog.info(requestId, "privacy", fields, start);
        }
        catch (RuntimeException exception) {
            throw AdvisorStepLog.error(requestId, "privacy", fields, start, exception);
        }
        return chain.nextCall(next);
    }
}
