package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.RetrievalReport;
import es.clavei.coworkrag.application.RetrievalService;
import es.clavei.coworkrag.config.JacksonConfiguration;
import es.clavei.coworkrag.domain.error.ProviderException;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.DocumentStatus;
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

@WebMvcTest(controllers = RetrieveController.class)
@Import({ApiExceptionHandler.class, JacksonConfiguration.class})
@ActiveProfiles("fake")
class RetrieveControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RetrievalService retrievalService;

    @Test
    void retrieveReturnsChunksAndGate() throws Exception {
        Chunk chunk = new Chunk("a.md#0", "a.md", 0, "Doc > S", null, "texto");
        RetrievedChunk result = new RetrievedChunk(chunk, "Doc", DocumentStatus.CURRENT, 0.81, null, 0.81);
        when(retrievalService.retrieve(eq("¿pregunta?"), isNull(), isNull()))
                .thenReturn(new RetrievalReport(List.of(result), 0.81, 0.0, true, List.of()));
        mockMvc.perform(post("/api/v1/debug/retrieve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"¿pregunta?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chunks[0].chunk_id").value("a.md#0"))
                .andExpect(jsonPath("$.chunks[0].doc_status").value("current"))
                .andExpect(jsonPath("$.chunks[0].vector_score").value(0.81))
                .andExpect(jsonPath("$.best_similarity").value(0.81))
                .andExpect(jsonPath("$.threshold").value(0.0))
                .andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.redactions").isEmpty());
    }

    @Test
    void blankQuestionReturns422() throws Exception {
        when(retrievalService.retrieve(eq(""), isNull(), isNull()))
                .thenThrow(new IllegalArgumentException("question must not be blank"));
        mockMvc.perform(post("/api/v1/debug/retrieve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("question must not be blank"));
    }

    @Test
    void unavailableDependencyReturns503() throws Exception {
        when(retrievalService.retrieve(eq("hola"), isNull(), isNull()))
                .thenThrow(new ProviderException("Database unavailable"));
        mockMvc.perform(post("/api/v1/debug/retrieve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"hola\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("Database unavailable"));
    }
}
