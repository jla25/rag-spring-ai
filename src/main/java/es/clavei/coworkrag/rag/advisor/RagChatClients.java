package es.clavei.coworkrag.rag.advisor;

import es.clavei.coworkrag.domain.port.ChunkRetriever;
import es.clavei.coworkrag.domain.port.PrivacyGuard;
import es.clavei.coworkrag.domain.port.PromptRepository;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.StructuredOutputValidationAdvisor;
import org.springframework.ai.chat.model.ChatModel;

/** Monta el {@link ChatClient} con la cadena de advisors de la consulta. */
public final class RagChatClients {

    private RagChatClients() {
    }

    public static ChatClient create(
            ChatModel chatModel,
            PrivacyGuard privacy,
            boolean logQuestion,
            ChunkRetriever vectorRetriever,
            ChunkRetriever hybridRetriever,
            PromptRepository prompts) {
        return ChatClient.builder(chatModel)
                .defaultAdvisors(
                        new PrivacyAdvisor(privacy, logQuestion),
                        new RetrievalAdvisor(vectorRetriever, hybridRetriever),
                        new RelevanceGateAdvisor(),
                        new CitationValidationAdvisor(),
                        new ContextAugmentationAdvisor(prompts),
                        new JsonFenceAdvisor(),
                        StructuredOutputValidationAdvisor.builder()
                                .outputJsonSchema(LlmAnswerSchema.JSON)
                                .maxRepeatAttempts(1)
                                .advisorOrder(AdvisorOrders.STRUCTURED_OUTPUT)
                                .build())
                .build();
    }
}
