package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.RagQueryService;
import es.clavei.coworkrag.config.JacksonConfiguration;
import es.clavei.coworkrag.domain.error.InvalidLlmOutputException;
import es.clavei.coworkrag.domain.error.ProviderException;
import es.clavei.coworkrag.domain.model.Answer;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.Source;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AskController.class)
@Import({ApiExceptionHandler.class, JacksonConfiguration.class})
@ActiveProfiles("fake")
class AskControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RagQueryService ragQueryService;

    @Test
    void askReturnsAnswerWithSources() throws Exception {
        Source source = new Source(
                "02.md",
                "Política de vacaciones",
                "Vacaciones > Días",
                null,
                "02.md#1",
                "12 días el primer año.",
                DocumentStatus.CURRENT);
        when(this.ragQueryService.ask(eq("  ¿Cuántos días de vacaciones tengo?  ")))
                .thenReturn(new Answer("a".repeat(32), true, "12 días.", List.of(source), List.of()));
        this.mockMvc.perform(post("/api/v1/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"  ¿Cuántos días de vacaciones tengo?  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.request_id").value("a".repeat(32)))
                .andExpect(jsonPath("$.found").value(true))
                .andExpect(jsonPath("$.answer").value("12 días."))
                .andExpect(jsonPath("$.redactions").isEmpty())
                .andExpect(jsonPath("$.sources[0].doc_id").value("02.md"))
                .andExpect(jsonPath("$.sources[0].title").value("Política de vacaciones"))
                .andExpect(jsonPath("$.sources[0].section").value("Vacaciones > Días"))
                .andExpect(jsonPath("$.sources[0].page").isEmpty())
                .andExpect(jsonPath("$.sources[0].chunk_id").value("02.md#1"))
                .andExpect(jsonPath("$.sources[0].snippet").value("12 días el primer año."))
                .andExpect(jsonPath("$.sources[0].status").value("current"));
    }

    @Test
    void askNotFoundIs200WithFoundFalse() throws Exception {
        when(this.ragQueryService.ask(eq("¿Horario del comedor?")))
                .thenReturn(new Answer("b".repeat(32), false, RagQueryService.NOT_FOUND_ANSWER, List.of(), List.of()));
        this.mockMvc.perform(post("/api/v1/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"¿Horario del comedor?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.found").value(false))
                .andExpect(jsonPath("$.answer").value(RagQueryService.NOT_FOUND_ANSWER))
                .andExpect(jsonPath("$.sources").isEmpty());
    }

    @Test
    void emptyBlankOrTooLongQuestionIs422() throws Exception {
        when(this.ragQueryService.ask(any())).thenAnswer(invocation -> {
            String question = invocation.getArgument(0);
            if (question != null && question.length() > 1000) {
                throw new IllegalArgumentException("question must be at most 1000 characters");
            }
            throw new IllegalArgumentException("question must not be blank");
        });
        String[] payloads = {
                "{\"question\":\"\"}",
                "{\"question\":\"   \"}",
                "{\"question\":\"" + "x".repeat(1001) + "\"}",
                "{}"
        };
        for (String payload : payloads) {
            this.mockMvc.perform(post("/api/v1/ask").contentType(MediaType.APPLICATION_JSON).content(payload))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.detail").exists());
        }
    }

    @Test
    void llmTimeoutIs503() throws Exception {
        when(this.ragQueryService.ask(eq("q"))).thenThrow(new ProviderException("Gemini LLM timed out"));
        this.mockMvc.perform(post("/api/v1/ask").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("Gemini LLM timed out"));
    }

    @Test
    void askReportsRedactionsButNeverTheValues() throws Exception {
        when(this.ragQueryService.ask(eq("Mi RFC es GODE561231GR8, ¿cuándo me pagan la nómina?")))
                .thenReturn(new Answer(
                        "c".repeat(32),
                        true,
                        "Los días 15 y último de cada mes.",
                        List.of(),
                        List.of("RFC")));
        String body = this.mockMvc.perform(post("/api/v1/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Mi RFC es GODE561231GR8, ¿cuándo me pagan la nómina?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.redactions[0]").value("RFC"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(body).doesNotContain("GODE561231GR8");
    }

    @Test
    void invalidLlmOutputIs502() throws Exception {
        when(this.ragQueryService.ask(eq("q"))).thenThrow(new InvalidLlmOutputException("invalid twice"));
        this.mockMvc.perform(post("/api/v1/ask").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.detail").value("invalid twice"));
    }
}
