package com.dev.api.common.fake;

import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;
import com.dev.api.common.port.spi.CrudPersistencePort;

import java.util.ArrayList;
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

    /** La page {@code query} de {@code items}. */
    public static <T> Page<T> page(List<T> items, PageQuery query) {
        int from = (int) Math.min(query.offset(), items.size());
        int to = Math.min(from + query.size(), items.size());
        return new Page<>(items.subList(from, to), query.page(), query.size(), items.size());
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
