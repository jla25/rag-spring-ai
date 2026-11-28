package es.clavei.coworkrag.api;

import es.clavei.coworkrag.application.CalibrationService;
import es.clavei.coworkrag.application.EvalRunService;
import es.clavei.coworkrag.config.JacksonConfiguration;
import es.clavei.coworkrag.domain.error.EvalConflictException;
import es.clavei.coworkrag.domain.error.EvalNotFoundException;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = EvalController.class)
@Import({ApiExceptionHandler.class, JacksonConfiguration.class})
@ActiveProfiles("fake")
class EvalControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EvalRunService evalRunService;

    @MockitoBean
    private CalibrationService calibrationService;

    @MockitoBean
    private RagMetrics ragMetrics;

    @Test
    void startReturnsAcceptedAndLocation() throws Exception {
        UUID id = UUID.fromString("11111111-1111-1111-1111-111111111111");
        when(this.evalRunService.start(any())).thenReturn(new EvalRunService.Started(id, "queued"));

        this.mockMvc.perform(post("/api/v1/eval/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dataset\":\"main\",\"label\":\"demo\"}"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", containsString(id.toString())))
                .andExpect(jsonPath("$.run_id").value(id.toString()))
                .andExpect(jsonPath("$.status").value("queued"));
        verify(this.ragMetrics).evalRun();
    }

    @Test
    void aRunningEvaluationIs409() throws Exception {
        when(this.evalRunService.start(any()))
                .thenThrow(new EvalConflictException("another evaluation is already running"));

        this.mockMvc.perform(post("/api/v1/eval/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dataset\":\"main\",\"label\":\"demo\"}"))
                .andExpect(status().isConflict());
        verify(this.ragMetrics, never()).evalRun();
    }

    @Test
    void anUnknownDatasetIs404() throws Exception {
        when(this.evalRunService.start(any()))
                .thenThrow(new EvalNotFoundException("evaluation dataset not found: nope"));

        this.mockMvc.perform(post("/api/v1/eval/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dataset\":\"nope\",\"label\":\"demo\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void anInvalidLaunchIs422() throws Exception {
        when(this.evalRunService.start(any())).thenThrow(new IllegalArgumentException("label must not be blank"));

        this.mockMvc.perform(post("/api/v1/eval/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dataset\":\"main\",\"label\":\"\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void aReportThatIsNotDoneIs409() throws Exception {
        UUID id = UUID.fromString("22222222-2222-2222-2222-222222222222");
        when(this.evalRunService.report(id))
                .thenThrow(new EvalConflictException("evaluation run has not finished"));

        this.mockMvc.perform(get("/api/v1/eval/runs/" + id + "/report.json"))
                .andExpect(status().isConflict());
    }

    @Test
    void aFinishedReportIsAnAttachment() throws Exception {
        UUID id = UUID.fromString("33333333-3333-3333-3333-333333333333");
        when(this.evalRunService.report(id)).thenReturn(Map.of("label", "demo"));

        this.mockMvc.perform(get("/api/v1/eval/runs/" + id + "/report.json"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("demo.json")))
                .andExpect(jsonPath("$.label").value("demo"));
    }

    @Test
    void calibrationReturnsTheProposal() throws Exception {
        when(this.calibrationService.calibrate(any(), any()))
                .thenReturn(Map.of("proposed_threshold", 0.58, "narrow_margin", false));

        this.mockMvc.perform(post("/api/v1/eval/calibration")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasets\":[\"main\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.proposed_threshold").value(0.58));
    }

    @Test
    void compareReturnsTheDelta() throws Exception {
        UUID a = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID b = UUID.fromString("22222222-2222-2222-2222-222222222222");
        when(this.evalRunService.compare(a, b)).thenReturn(Map.of("metrics", Map.of()));

        this.mockMvc.perform(get("/api/v1/eval/runs/compare").param("a", a.toString()).param("b", b.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metrics").isMap());
    }

    @Test
    void compareOfAnUnfinishedRunIs409() throws Exception {
        UUID a = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID b = UUID.fromString("22222222-2222-2222-2222-222222222222");
        when(this.evalRunService.compare(a, b))
                .thenThrow(new EvalConflictException("evaluation run has not finished"));

        this.mockMvc.perform(get("/api/v1/eval/runs/compare").param("a", a.toString()).param("b", b.toString()))
                .andExpect(status().isConflict());
    }
}
