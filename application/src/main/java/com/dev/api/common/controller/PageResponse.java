package com.dev.api.common.controller;

import com.dev.api.common.model.Page;

import java.util.List;
import java.util.function.Function;

/**
 * Une page de résultats : contrat commun à toutes les listes de l'API.
 *
 * @param items         les éléments de la page
 * @param page          numéro de la page, à partir de 0. Ex. {@code 0}
 * @param size          taille de page demandée (1 à 100). Ex. {@code 20}
 * @param totalElements nombre total d'éléments, toutes pages confondues. Ex. {@code 134}
 * @param totalPages    nombre total de pages. Ex. {@code 7}
 */
public record PageResponse<T>(List<T> items, int page, int size, long totalElements, int totalPages) {

    public static <M, T> PageResponse<T> from(Page<M> page, Function<M, T> toResponse) {
        return new PageResponse<>(page.items().stream().map(toResponse).toList(),
                page.page(), page.size(), page.totalElements(), page.totalPages());
    }

    /** Une page dont les éléments sont déjà convertis (avec leurs relations : {@code <M>Includes.render}). */
    public static <T> PageResponse<T> of(Page<?> page, List<T> items) {
        return new PageResponse<>(items, page.page(), page.size(), page.totalElements(), page.totalPages());
    }
}
