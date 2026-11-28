package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.IngestionService;
import es.clavei.coworkrag.config.JacksonConfiguration;
import es.clavei.coworkrag.domain.error.ProviderException;
import es.clavei.coworkrag.domain.model.FailedDocument;
import es.clavei.coworkrag.domain.model.IngestionReport;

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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = IngestionController.class)
@Import({ApiExceptionHandler.class, JacksonConfiguration.class})
@ActiveProfiles("fake")
class IngestionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private IngestionService ingestionService;

    @MockitoBean
    private RagMetrics ragMetrics;

    @Test
    void ingestReturnsTheReport() throws Exception {
        when(ingestionService.run(false)).thenReturn(new IngestionReport(
                13, 0, 0, 0, List.of(new FailedDocument("roto.pdf", "bad")), 67, 67, 12));
        mockMvc.perform(post("/api/v1/ingest").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.new").value(13))
                .andExpect(jsonPath("$.chunks_written").value(67))
                .andExpect(jsonPath("$.embeddings_written").value(67))
                .andExpect(jsonPath("$.failed[0].path").value("roto.pdf"))
                .andExpect(jsonPath("$.failed[0].error").value("bad"));
        verify(this.ragMetrics).ingestDocuments(13);
    }

    @Test
    void ingestPassesForceFlag() throws Exception {
        when(ingestionService.run(true)).thenReturn(new IngestionReport(0, 0, 0, 0, List.of(), 0, 0, 1));
        mockMvc.perform(post("/api/v1/ingest").param("force", "true"))
                .andExpect(status().isOk());
        verify(ingestionService).run(eq(true));
    }

    @Test
    void unavailableDependencyReturns503() throws Exception {
        when(ingestionService.run(false)).thenThrow(new ProviderException("Database unavailable"));
        mockMvc.perform(post("/api/v1/ingest"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("Database unavailable"));
    }
}
