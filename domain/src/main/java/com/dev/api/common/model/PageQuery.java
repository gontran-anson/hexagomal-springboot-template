package com.dev.api.common.model;

/**
 * Une demande de page : numéro (à partir de 0) et taille.
 *
 * Les valeurs hors bornes sont <b>ramenées</b> dans les bornes plutôt que refusées : une page trop grande
 * ne doit jamais pouvoir charger toute la table (taille max {@value #MAX_SIZE}).
 */
public record PageQuery(int page, int size) {

    public static final int MAX_SIZE = 100;

    public PageQuery {
        page = Math.max(page, 0);
        size = Math.min(Math.max(size, 1), MAX_SIZE);
    }

    public static PageQuery of(int page, int size) {
        return new PageQuery(page, size);
    }

    public long offset() {
        return (long) page * size;
    }
}
