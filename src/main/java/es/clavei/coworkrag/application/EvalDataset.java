package es.clavei.coworkrag.application;

import java.util.List;

/** Conjunto tal como está en {@code eval/datasets}, más su nombre. */
public record EvalDataset(String name, String description, List<?> questions) {
}
