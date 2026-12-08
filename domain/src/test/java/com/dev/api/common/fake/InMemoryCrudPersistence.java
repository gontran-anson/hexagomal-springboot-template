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
        List<T> all = new ArrayList<>(store.values());
        int from = (int) Math.min(query.offset(), all.size());
        int to = Math.min(from + query.size(), all.size());
        return new Page<>(all.subList(from, to), query.page(), query.size(), all.size());
    }

    @Override
    public boolean existsById(ID id) {
        return store.containsKey(id);
    }

    @Override
    public void deleteById(ID id) {
        store.remove(id);
    }
}
