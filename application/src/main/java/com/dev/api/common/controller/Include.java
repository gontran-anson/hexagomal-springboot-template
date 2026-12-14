package com.dev.api.common.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Les relations demandées par {@code ?include=author,comments.author} : un arbre, {@value #MAX_DEPTH} niveaux au
 * plus. Un nom inconnu ou une forme invalide → 400. Rendu : {@link Includes#render}.
 */
public final class Include {

    public static final int MAX_DEPTH = 3;
    private static final int MAX_NAMES = 20;

    /** Aucune relation demandée (celles prévues par le DTO restent incluses). */
    public static final Include NONE = new Include(Map.of(), 1);

    private final Map<String, Include> nested;
    private final int level;

    private Include(Map<String, Include> nested, int level) {
        this.nested = nested;
        this.level = level;
    }

    /** {@code null} ou vide → {@link #NONE}. */
    public static Include parse(String text) {
        if (text == null || text.isBlank()) return NONE;
        Map<String, Object> tree = new LinkedHashMap<>();
        int count = 0;
        for (String path : text.split(",")) {
            if (path.isBlank()) continue;
            String[] names = path.trim().split("\\.", -1);
            if (names.length > MAX_DEPTH) throw invalid("include '" + path.trim() + "' is deeper than " + MAX_DEPTH + " levels");
            if (++count > MAX_NAMES) throw invalid("at most " + MAX_NAMES + " includes");
            Map<String, Object> node = tree;
            for (String name : names) {
                if (!name.matches("[A-Za-z][A-Za-z0-9]*")) throw invalid("invalid include '" + path.trim() + "'");
                @SuppressWarnings("unchecked")
                Map<String, Object> child = (Map<String, Object>) node.computeIfAbsent(name, n -> new LinkedHashMap<String, Object>());
                node = child;
            }
        }
        return of(tree, 1);
    }

    @SuppressWarnings("unchecked")
    private static Include of(Map<String, Object> tree, int level) {
        Map<String, Include> nested = new LinkedHashMap<>();
        tree.forEach((name, child) -> nested.put(name, of((Map<String, Object>) child, level + 1)));
        return new Include(nested, level);
    }

    public Set<String> names() {
        return nested.keySet();
    }

    /** Les sous-relations demandées pour {@code name} ({@code comments.author} → {@code author}). */
    public Include get(String name) {
        return nested.getOrDefault(name, new Include(Map.of(), level + 1));
    }

    /** Ajoute les relations toujours incluses, sauf au-delà de {@value #MAX_DEPTH} niveaux (cycles bornés). */
    Include withDefaults(Collection<String> defaults) {
        if (defaults.isEmpty() || level > MAX_DEPTH) return this;
        Map<String, Include> all = new LinkedHashMap<>(nested);
        defaults.forEach(name -> all.putIfAbsent(name, new Include(Map.of(), level + 1)));
        return new Include(all, level);
    }

    /** Au-delà de {@value #MAX_DEPTH} niveaux, plus rien n'est chargé. */
    boolean exhausted() {
        return level > MAX_DEPTH;
    }

    void requireOnly(Set<String> available, String resource) {
        for (String name : nested.keySet()) {
            if (!available.contains(name)) {
                throw invalid("unknown include '" + name + "' on " + resource + " (available: "
                        + (available.isEmpty() ? "none" : String.join(", ", new TreeSet<>(available))) + ")");
            }
        }
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
