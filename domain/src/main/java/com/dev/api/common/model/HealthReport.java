package com.dev.api.common.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Verdict de santé du service : un statut global + le détail de chaque sonde.
 *
 * Le statut global est {@code UP} seulement si <b>toutes</b> les sondes sont {@code UP}.
 * Le détail nomme la sonde tombée et son message d'erreur, pour diagnostiquer sans ouvrir de shell.
 */
public record HealthReport(Status status, Map<String, Check> checks) {

    public enum Status { UP, DOWN }

    /** Résultat d'une sonde. {@code error} est {@code null} quand la sonde est {@code UP}. */
    public record Check(Status status, String error) {

        public static Check up() {
            return new Check(Status.UP, null);
        }

        public static Check down(String error) {
            return new Check(Status.DOWN, error);
        }
    }

    public HealthReport {
        checks = Collections.unmodifiableMap(new LinkedHashMap<>(checks)); // garde l'ordre des sondes
    }

    public static HealthReport of(Map<String, Check> checks) {
        boolean allUp = checks.values().stream().allMatch(c -> c.status() == Status.UP);
        return new HealthReport(allUp ? Status.UP : Status.DOWN, checks);
    }

    public boolean isUp() {
        return status == Status.UP;
    }
}
