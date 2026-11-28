package es.clavei.coworkrag.evaluation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Umbral propuesto: punto medio entre el máximo de las ajenas y el mínimo de las respondibles. */
public final class Calibration {

    public static final double NARROW_MARGIN = 0.03;

    private Calibration() {
    }

    public record Score(String question, Double bestSimilarity) {
    }

    public record Group(List<Score> scores) {

        public Group {
            scores = scores == null ? List.of() : List.copyOf(scores);
        }

        public int count() {
            return scores.size();
        }

        public Double max() {
            return scored().stream().max(Double::compareTo).orElse(null);
        }

        public Double min() {
            return scored().stream().min(Double::compareTo).orElse(null);
        }

        public Double mean() {
            List<Double> values = scored();
            if (values.isEmpty()) {
                return null;
            }
            return EvalRunner.round(values.stream().mapToDouble(Double::doubleValue).sum() / values.size(), 3);
        }

        private List<Double> scored() {
            return scores.stream().map(Score::bestSimilarity).filter(Objects::nonNull).toList();
        }
    }

    public record Proposal(Group offTopic, Group unanswerable, Group answerable, double proposedThreshold, double margin, boolean narrowMargin) {
    }

    public static Proposal propose(Group offTopic, Group unanswerable, Group answerable) {
        Group off = offTopic == null ? new Group(List.of()) : offTopic;
        Group none = unanswerable == null ? new Group(List.of()) : unanswerable;
        Group yes = answerable == null ? new Group(List.of()) : answerable;
        Double maxOff = off.max();
        Double minYes = yes.min();
        if (maxOff == null || minYes == null) {
            throw new IllegalArgumentException("calibration needs off-topic and answerable scores");
        }
        double proposed = EvalRunner.round((maxOff + minYes) / 2.0, 3);
        double margin = EvalRunner.round(minYes - maxOff, 3);
        return new Proposal(off, none, yes, proposed, margin, margin < NARROW_MARGIN);
    }

    public static Map<String, Object> toMap(Proposal proposal) {
        Map<String, Object> groups = new LinkedHashMap<>();
        groups.put("off_topic", groupMap(proposal.offTopic()));
        groups.put("unanswerable", groupMap(proposal.unanswerable()));
        groups.put("answerable", groupMap(proposal.answerable()));
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("groups", groups);
        map.put("proposed_threshold", proposal.proposedThreshold());
        map.put("margin", proposal.margin());
        map.put("narrow_margin", proposal.narrowMargin());
        return map;
    }

    private static Map<String, Object> groupMap(Group group) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("count", group.count());
        map.put("max", group.max() == null ? null : EvalRunner.round(group.max(), 3));
        map.put("min", group.min() == null ? null : EvalRunner.round(group.min(), 3));
        map.put("mean", group.mean());
        List<Map<String, Object>> scores = new ArrayList<>();
        for (Score score : group.scores()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("question", score.question());
            row.put("best_similarity", score.bestSimilarity() == null
                    ? null
                    : EvalRunner.round(score.bestSimilarity(), 3));
            scores.add(row);
        }
        map.put("scores", scores);
        return map;
    }
}
