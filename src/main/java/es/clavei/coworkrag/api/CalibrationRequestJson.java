package es.clavei.coworkrag.api;

import java.util.List;

/** Cuerpo de {@code POST /eval/calibration}. */
public record CalibrationRequestJson(List<String> datasets, List<String> offTopic) {
}