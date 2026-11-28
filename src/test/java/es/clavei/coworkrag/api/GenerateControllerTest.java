package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.GenerateReport;
import es.clavei.coworkrag.application.RagQueryService;
import es.clavei.coworkrag.config.JacksonConfiguration;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.LlmAnswer;
import es.clavei.coworkrag.domain.model.RetrievedChunk;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = GenerateController.class)
@Import({ApiExceptionHandler.class, JacksonConfiguration.class})
@ActiveProfiles("fake")
class GenerateControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RagQueryService ragQueryService;

    @Test
    void generateReturnsChunksAndRawLlmOutput() throws Exception {
        Chunk chunk = new Chunk("a.md#0", "a.md", 0, "Doc > S", null, "texto");
        RetrievedChunk retrieved = new RetrievedChunk(chunk, "Doc", DocumentStatus.CURRENT, 0.81, null, 0.81);
        LlmAnswer llm = new LlmAnswer(true, "hola", List.of("a.md#0", "x.md#9"));
        when(this.ragQueryService.generate(eq("¿pregunta?"), isNull()))
                .thenReturn(new GenerateReport(List.of(retrieved), 0.81, 0.0, true, List.of(), llm, List.of("x.md#9")));
        this.mockMvc.perform(post("/api/v1/debug/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"¿pregunta?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chunks[0].chunk_id").value("a.md#0"))
                .andExpect(jsonPath("$.best_similarity").value(0.81))
                .andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.llm.found").value(true))
                .andExpect(jsonPath("$.llm.answer").value("hola"))
                .andExpect(jsonPath("$.llm.cited_chunk_ids[0]").value("a.md#0"))
                .andExpect(jsonPath("$.llm.cited_chunk_ids[1]").value("x.md#9"))
                .andExpect(jsonPath("$.llm.discarded_citations[0]").value("x.md#9"));
    }

    @Test
    void blankQuestionReturns422() throws Exception {
        when(this.ragQueryService.generate(eq(""), isNull()))
                .thenThrow(new IllegalArgumentException("question must not be blank"));
        this.mockMvc.perform(post("/api/v1/debug/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("question must not be blank"));
    }
}
