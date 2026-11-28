package es.clavei.coworkrag.evaluation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Diferencia b − a entre dos informes de evaluación. */
public final class EvalCompare {

    private EvalCompare() {
    }

    public static Map<String, Object> diff(Map<String, Object> a, Map<String, Object> b) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("a", identity(a));
        out.put("b", identity(b));
        out.put("metrics", metrics(a, b));
        out.put("questions", questions(a, b));
        return out;
    }

    private static Map<String, Object> identity(Map<String, Object> report) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("label", report.get("label"));
        return map;
    }

    private static Map<String, Object> metrics(Map<String, Object> a, Map<String, Object> b) {
        Map<String, Object> as = map(a.get("summary"));
        Map<String, Object> bs = map(b.get("summary"));
        Map<String, Object> ar = map(as.get("retrieval"));
        Map<String, Object> br = map(bs.get("retrieval"));
        Map<String, Object> aa = map(as.get("answers"));
        Map<String, Object> ba = map(bs.get("answers"));
        Map<String, Object> af = map(as.get("faithfulness"));
        Map<String, Object> bf = map(bs.get("faithfulness"));
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("hit_rate_at_k", triple(rate(ar.get("hit_rate_at_k")), rate(br.get("hit_rate_at_k"))));
        metrics.put("mrr", triple(number(ar.get("mrr")), number(br.get("mrr"))));
        metrics.put("runs_passed", triple(rate(aa.get("runs_passed")), rate(ba.get("runs_passed"))));
        metrics.put("abstention", triple(rate(aa.get("abstention")), rate(ba.get("abstention"))));
        metrics.put("current_version", triple(rate(aa.get("current_version")), rate(ba.get("current_version"))));
        metrics.put("privacy", triple(rate(aa.get("privacy")), rate(ba.get("privacy"))));
        metrics.put("faithfulness", triple(number(af.get("mean_score")), number(bf.get("mean_score"))));
        return metrics;
    }

    private static List<Map<String, Object>> questions(Map<String, Object> a, Map<String, Object> b) {
        Map<Integer, Map<String, Object>> left = byId(a);
        Map<Integer, Map<String, Object>> right = byId(b);
        TreeSet<Integer> ids = new TreeSet<>();
        ids.addAll(left.keySet());
        ids.addAll(right.keySet());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Integer id : ids) {
            Map<String, Object> qa = left.getOrDefault(id, Map.of());
            Map<String, Object> qb = right.getOrDefault(id, Map.of());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", id);
            row.put("pass_rate", triple(passRate(qa), passRate(qb)));
            Map<String, Object> stable = new LinkedHashMap<>();
            stable.put("a", qa.get("stable"));
            stable.put("b", qb.get("stable"));
            row.put("stable", stable);
            row.put("first_hit_rank", triple(number(map(qa.get("retrieval")).get("first_hit_rank")),
                    number(map(qb.get("retrieval")).get("first_hit_rank"))));
            rows.add(row);
        }
        return rows;
    }

    private static Map<Integer, Map<String, Object>> byId(Map<String, Object> report) {
        Map<Integer, Map<String, Object>> map = new LinkedHashMap<>();
        for (Object raw : list(report.get("questions"))) {
            Map<String, Object> question = map(raw);
            Object id = question.get("id");
            if (id instanceof Number number) {
                map.put(number.intValue(), question);
            }
        }
        return map;
    }

    private static Double passRate(Map<String, Object> question) {
        Object stored = question.get("pass_rate");
        if (stored instanceof Number number) {
            return number.doubleValue();
        }
        List<?> runs = list(question.get("runs"));
        if (runs.isEmpty()) {
            return null;
        }
        long passed = runs.stream().map(EvalCompare::map).filter(run -> Boolean.TRUE.equals(run.get("passed"))).count();
        return EvalRunner.round(passed / (double) runs.size(), 3);
    }

    private static Map<String, Object> triple(Double left, Double right) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("a", left);
        map.put("b", right);
        map.put("delta", left == null || right == null ? null : EvalRunner.round(right - left, 3));
        return map;
    }

    private static Double rate(Object value) {
        return number(map(value).get("rate"));
    }

    private static Double number(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private static List<?> list(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }
}
