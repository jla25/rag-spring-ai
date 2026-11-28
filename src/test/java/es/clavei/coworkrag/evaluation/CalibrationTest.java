package es.clavei.coworkrag.evaluation;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CalibrationTest {

    @Test
    void proposedThresholdIsTheMidpoint() {
        Calibration.Proposal proposal = Calibration.propose(
                new Calibration.Group(List.of(
                        new Calibration.Score("mundial", 0.40),
                        new Calibration.Score("paella", 0.50))),
                new Calibration.Group(List.of(new Calibration.Score("comedor", 0.70))),
                new Calibration.Group(List.of(
                        new Calibration.Score("vacaciones", 0.80),
                        new Calibration.Score("nomina", 0.90))));
        assertThat(proposal.proposedThreshold()).isEqualTo(0.65);
        assertThat(proposal.margin()).isEqualTo(0.30);
        assertThat(proposal.narrowMargin()).isFalse();
        assertThat(proposal.unanswerable().max()).isEqualTo(0.70);
    }

    @Test
    void aMarginBelowThreeHundredthsIsNarrow() {
        Calibration.Proposal proposal = Calibration.propose(
                new Calibration.Group(List.of(new Calibration.Score("ajena", 0.58))),
                new Calibration.Group(List.of()),
                new Calibration.Group(List.of(new Calibration.Score("nominal", 0.60))));
        assertThat(proposal.proposedThreshold()).isEqualTo(0.59);
        assertThat(proposal.margin()).isEqualTo(0.02);
        assertThat(proposal.narrowMargin()).isTrue();
    }

    @Test
    void unanswerableScoresDoNotSetTheThreshold() {
        Calibration.Proposal proposal = Calibration.propose(
                new Calibration.Group(List.of(new Calibration.Score("ajena", 0.10))),
                new Calibration.Group(List.of(new Calibration.Score("sin respuesta", 0.99))),
                new Calibration.Group(List.of(new Calibration.Score("nominal", 0.90))));
        assertThat(proposal.proposedThreshold()).isEqualTo(0.50);
        assertThat(proposal.margin()).isEqualTo(0.80);
    }

    @Test
    void missingGroupsFail() {
        assertThatThrownBy(() -> Calibration.propose(
                        new Calibration.Group(List.of()),
                        new Calibration.Group(List.of()),
                        new Calibration.Group(List.of(new Calibration.Score("a", 0.9)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("off-topic and answerable");
    }

    @Test
    void offtopicJsonLoadsAsAjena() {
        List<EvalQuestion> questions = EvalDatasets.loadQuestions(java.nio.file.Path.of("eval/datasets/offtopic.json"));
        assertThat(questions).hasSize(4);
        assertThat(questions).allMatch(question -> "ajena".equals(question.category()));
        assertThat(questions).allMatch(question -> !question.expectedFound());
    }

    @Test
    void toMapUsesSnakeCaseGroups() {
        Map<String, Object> map = Calibration.toMap(Calibration.propose(
                new Calibration.Group(List.of(new Calibration.Score("ajena", 0.4))),
                new Calibration.Group(List.of()),
                new Calibration.Group(List.of(new Calibration.Score("ok", 0.8)))));
        assertThat(map).containsKeys("groups", "proposed_threshold", "margin", "narrow_margin");
        @SuppressWarnings("unchecked")
        Map<String, Object> groups = (Map<String, Object>) map.get("groups");
        assertThat(groups).containsKeys("off_topic", "unanswerable", "answerable");
    }
}
