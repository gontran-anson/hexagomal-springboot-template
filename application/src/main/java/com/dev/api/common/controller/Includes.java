package com.dev.api.common.controller;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;

/** Rendu des réponses avec leurs relations (ADR-0012), et petits outils pour les {@link Relation} générées. */
public final class Includes {

    private Includes() {
    }

    /**
     * Les réponses de {@code models}, avec les relations demandées et celles toujours incluses : une requête par
     * relation pour toute la liste.
     *
     * @param resource   nom du modèle, pour le message d'erreur ({@code Post})
     * @param toResponse construit une réponse ; reçoit la valeur d'une relation par son nom ({@code null} si non incluse)
     */
    public static <M, R> List<R> render(String resource, List<M> models, Include include, List<? extends Relation<M>> relations,
                                        Function<M, UUID> id, BiFunction<M, Function<String, Object>, R> toResponse) {
        Map<String, Relation<M>> byName = new LinkedHashMap<>();
        relations.forEach(r -> byName.put(r.name(), r));
        Include effective = include.withDefaults(relations.stream().filter(Relation::preloaded).map(Relation::name).toList());
        Map<String, Map<UUID, ?>> loaded = new HashMap<>();
        if (!effective.exhausted()) {
            effective.requireOnly(byName.keySet(), resource);
            if (!models.isEmpty()) {
                for (String name : effective.names()) loaded.put(name, byName.get(name).load(models, effective.get(name)));
            }
        }
        return models.stream().map(m -> toResponse.apply(m, name -> {
            Map<UUID, ?> values = loaded.get(name);
            return values == null ? null : values.get(id.apply(m));
        })).toList();
    }

    /** Les clés non nulles, sans doublon : {@code ids(posts, Post::authorId)}. */
    public static <M> Set<UUID> ids(Collection<M> models, Function<M, UUID> key) {
        Set<UUID> ids = new LinkedHashSet<>();
        models.stream().map(key).filter(Objects::nonNull).forEach(ids::add);
        return ids;
    }

    /** Indexe {@code items} par clé. */
    public static <T> Map<UUID, T> byKey(Collection<T> items, Function<T, UUID> key) {
        Map<UUID, T> map = new HashMap<>();
        items.forEach(item -> map.putIfAbsent(key.apply(item), item));
        return map;
    }

    /** Regroupe {@code items} par clé, dans leur ordre. */
    public static <T> Map<UUID, List<T>> groupBy(Collection<T> items, Function<T, UUID> key) {
        Map<UUID, List<T>> map = new HashMap<>();
        items.forEach(item -> map.computeIfAbsent(key.apply(item), k -> new java.util.ArrayList<>()).add(item));
        return map;
    }

    /** La valeur de chaque modèle, par son identifiant (valeurs {@code null} permises). */
    public static <M, V> Map<UUID, V> perModel(Collection<M> models, Function<M, UUID> id, Function<M, V> value) {
        Map<UUID, V> map = new HashMap<>();
        models.forEach(m -> map.put(id.apply(m), value.apply(m)));
        return map;
    }
}
