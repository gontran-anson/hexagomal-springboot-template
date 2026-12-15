package com.dev.api.common.fake;

import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;
import com.dev.api.common.port.spi.CrudPersistencePort;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Faux {@link CrudPersistencePort} en mémoire pour les tests unitaires du domaine (ordre d'insertion conservé).
 * Usage : {@code class InMemoryUserPersistence extends InMemoryCrudPersistence<User, UUID> implements UserPersistencePort}.
 */
public class InMemoryCrudPersistence<T, ID> implements CrudPersistencePort<T, ID> {

    private final Map<ID, T> store = new LinkedHashMap<>();
    private final java.util.Set<ID> known = new java.util.HashSet<>();
    private final Function<T, ID> idOf;

    public InMemoryCrudPersistence(Function<T, ID> idOf) {
        this.idOf = idOf;
    }

    @Override
    public T save(T entity) {
        store.put(idOf.apply(entity), entity);
        return entity;
    }

    @Override
    public Optional<T> findById(ID id) {
        return Optional.ofNullable(store.get(id));
    }

    @Override
    public Page<T> findAll(PageQuery query) {
        return page(stored(), query);
    }

    /** Tout le contenu, dans l'ordre d'insertion : base des requêtes d'une sous-classe ({@code findByAuthorIdIn}…). */
    protected List<T> stored() {
        return new ArrayList<>(store.values());
    }

    /** La page {@code query} de {@code items} (dans l'ordre d'insertion), filtres et ordre de {@code query} appliqués. */
    @SuppressWarnings("unchecked")
    public static <T> Page<T> page(List<T> items, PageQuery query) {
        List<T> inserted = items;
        items = items.stream().filter(item -> query.filters().stream().allMatch(f -> matches(item, f))).toList();
        Comparator<T> order = (a, b) -> 0;
        for (PageQuery.Order o : query.sort()) {
            Comparator<T> by = AUDIT.contains(o.field()) ? Comparator.comparingInt(inserted::indexOf)
                    : Comparator.comparing(item -> (Comparable<Object>) value(item, o.field()), Comparator.nullsLast(Comparator.naturalOrder()));
            order = order.thenComparing(o.descending() ? by.reversed() : by);
        }
        items = items.stream().sorted(order).toList();   // tri stable : l'ordre d'insertion départage
        int from = (int) Math.min(query.offset(), items.size());
        int to = Math.min(from + query.size(), items.size());
        return new Page<>(items.subList(from, to), query.page(), query.size(), items.size());
    }

    @SuppressWarnings("unchecked")
    private static boolean matches(Object item, PageQuery.Filter filter) {
        if (filter.operator() == PageQuery.Operator.SEARCH) {
            String text = filter.values().get(0).toString().toLowerCase(java.util.Locale.ROOT);
            return filter.fields().stream().map(f -> value(item, f))
                    .anyMatch(v -> v != null && v.toString().toLowerCase(java.util.Locale.ROOT).contains(text));
        }
        if (AUDIT.contains(filter.field())) return true;
        Object actual = value(item, filter.field());
        if (actual == null) return false;
        Comparable<Object> value = (Comparable<Object>) actual;
        return switch (filter.operator()) {
            case IN -> filter.values().stream().anyMatch(v -> value.compareTo(v) == 0);   // BigDecimal : 1.0 = 1.00
            case GTE -> value.compareTo(filter.values().get(0)) >= 0;
            case LTE -> value.compareTo(filter.values().get(0)) <= 0;
            case SEARCH -> throw new IllegalStateException("traité plus haut");
        };
    }

    // ponytail: les modèles n'ont pas createdAt / updatedAt : l'ordre d'insertion en tient lieu, leurs filtres sont
    // ignorés ici (testés sur la vraie base par le test fonctionnel du module).
    private static final java.util.Set<String> AUDIT = java.util.Set.of("createdAt", "updatedAt");

    private static Object value(Object item, String field) {
        if (AUDIT.contains(field)) return null;
        try {
            return item.getClass().getMethod(field).invoke(item);
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException("unknown field '" + field + "' on " + item.getClass().getSimpleName(), e);
        }
    }

    @Override
    public boolean existsById(ID id) {
        return store.containsKey(id) || known.contains(id);
    }

    /** {@code id} existe aussi (sans contenu) : une référence valide pour les tests d'un autre module. */
    public InMemoryCrudPersistence<T, ID> knowing(ID id) {
        known.add(id);
        return this;
    }

    @Override
    public void deleteById(ID id) {
        store.remove(id);
    }
}
