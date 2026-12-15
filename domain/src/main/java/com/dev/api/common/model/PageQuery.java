package com.dev.api.common.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Une demande de page : numéro (à partir de 0), taille, ordre et filtres.
 *
 * Les valeurs hors bornes sont <b>ramenées</b> dans les bornes plutôt que refusées : une page trop grande
 * ne doit jamais pouvoir charger toute la table (taille max {@value #MAX_SIZE}).
 * <pre>{@code
 * PageQuery.of(0, 20).sortedBy(List.of(Order.desc("createdAt")))
 *         .in("status", List.of("open", "late"))           // status IN (…)
 *         .between("amount", min, max)                      // amount >= min AND amount <= max
 *         .search(q, "title", "summary");                   // title ou summary contient q (sans casse)
 * }</pre>
 * Un champ est le nom Java du modèle ({@code authorId}, {@code createdAt}) : l'appelant (le contrôleur) n'en accepte
 * que de connus. Sans ordre : du plus ancien au plus récent ; l'ordre reste stable entre deux pages.
 */
public record PageQuery(int page, int size, List<Order> sort, List<Filter> filters) {

    public static final int MAX_SIZE = 100;

    public PageQuery {
        page = Math.max(page, 0);
        size = Math.min(Math.max(size, 1), MAX_SIZE);
        sort = List.copyOf(sort);
        filters = List.copyOf(filters);
    }

    public static PageQuery of(int page, int size) {
        return new PageQuery(page, size, List.of(), List.of());
    }

    public long offset() {
        return (long) page * size;
    }

    public PageQuery sortedBy(List<Order> order) {
        return new PageQuery(page, size, order, filters);
    }

    /** {@code field} vaut l'une des {@code values} ; sans valeur ({@code null} ou vide), pas de filtre. */
    public PageQuery in(String field, Collection<?> values) {
        return values == null || values.isEmpty() ? this : with(new Filter(field, Operator.IN, List.copyOf(values)));
    }

    /** {@code from <= field <= to}, bornes incluses ; une borne {@code null} est ignorée. */
    public <C extends Comparable<? super C>> PageQuery between(String field, C from, C to) {
        PageQuery query = from == null ? this : with(new Filter(field, Operator.GTE, List.of(from)));
        return to == null ? query : query.with(new Filter(field, Operator.LTE, List.of(to)));
    }

    /**
     * Recherche simple : l'un des {@code fields} (texte) contient {@code text}, sans tenir compte de la casse.
     * Sans texte ({@code null} ou blanc), pas de filtre. Sur une grosse table, ne profite d'aucun index : au-delà,
     * un moteur de recherche plein texte.
     */
    public PageQuery search(String text, String... fields) {
        return text == null || text.isBlank() ? this : with(new Filter(String.join(",", fields), Operator.SEARCH, List.of(text.strip())));
    }

    private PageQuery with(Filter filter) {
        List<Filter> all = new ArrayList<>(filters);
        all.add(filter);
        return new PageQuery(page, size, sort, all);
    }

    public record Order(String field, boolean descending) {
        public static Order asc(String field) {
            return new Order(field, false);
        }

        public static Order desc(String field) {
            return new Order(field, true);
        }
    }

    public enum Operator { IN, GTE, LTE, SEARCH }

    /**
     * {@code IN} : une ou plusieurs valeurs ; {@code GTE} / {@code LTE} : une seule, comparable ;
     * {@code SEARCH} : le texte cherché, dans les champs {@link #fields()}.
     */
    public record Filter(String field, Operator operator, List<?> values) {

        /** {@code SEARCH} porte plusieurs champs, séparés par des virgules. */
        public List<String> fields() {
            return List.of(field.split(","));
        }
    }
}
