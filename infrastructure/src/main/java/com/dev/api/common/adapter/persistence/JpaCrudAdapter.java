package com.dev.api.common.adapter.persistence;

import com.dev.api.common.exception.ConflictException;
import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;
import com.dev.api.common.port.spi.CrudPersistencePort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Implémentation JPA générique de {@link CrudPersistencePort}. Un adaptateur concret ne fournit que la conversion
 * entité ⇄ modèle :
 * <pre>{@code
 * @Repository
 * class UserJpaAdapter extends JpaCrudAdapter<User, UserEntity, UUID> implements UserPersistencePort {
 *     UserJpaAdapter(UserSpringDataRepository jpa) { super(jpa); }
 *     protected UserEntity toEntity(User model) { return UserEntity.from(model); }
 *     protected User toModel(UserEntity entity) { return entity.toModel(); }
 * }
 * }</pre>
 *
 * @param <M>  le modèle du domaine
 * @param <E>  l'entité JPA (ne sort jamais de l'infrastructure)
 * @param <ID> le type de l'identifiant
 */
public abstract class JpaCrudAdapter<M, E extends AuditableEntity, ID> implements CrudPersistencePort<M, ID> {

    /** Sans ordre explicite, une base peut renvoyer les lignes dans n'importe quel ordre entre deux pages. */
    private static final Sort STABLE_ORDER = Sort.by("createdAt", "id");

    protected final JpaRepository<E, ID> jpa;

    protected JpaCrudAdapter(JpaRepository<E, ID> jpa) {
        this.jpa = jpa;
    }

    protected abstract E toEntity(M model);

    protected abstract M toModel(E entity);

    /** Contrainte violée (unicité, clé étrangère…) → {@link ConflictException} (409) plutôt qu'une erreur 500. */
    @Override
    public M save(M model) {
        try {
            return toModel(jpa.save(toEntity(model)));
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("data integrity violation: " + rootMessage(e));
        }
    }

    @Override
    public Optional<M> findById(ID id) {
        return jpa.findById(id).map(this::toModel);
    }

    @Override
    public List<M> findAllByIds(Collection<ID> ids) {
        return ids.isEmpty() ? List.of() : jpa.findAllById(ids).stream().map(this::toModel).toList();
    }

    @Override
    public Page<M> findAll(PageQuery query) {
        return page(query, jpa::findAll);
    }

    /**
     * Une page d'une requête Spring Data, dans l'ordre stable de {@link #findAll} :
     * {@code page(query, p -> repository.findByAuthorIdIn(ids, p))}.
     */
    protected Page<M> page(PageQuery query, Function<Pageable, org.springframework.data.domain.Page<E>> fetch) {
        var result = fetch.apply(PageRequest.of(query.page(), query.size(), STABLE_ORDER));
        return new Page<>(result.map(this::toModel).getContent(), query.page(), query.size(), result.getTotalElements());
    }

    @Override
    public boolean existsById(ID id) {
        return jpa.existsById(id);
    }

    /** Suppression logique (voir {@link AuditableEntity}) : la ligne reste, ses références aussi. */
    @Override
    public void deleteById(ID id) {
        jpa.deleteById(id);
    }

    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null) root = root.getCause();
        String message = String.valueOf(root.getMessage());
        // ponytail: on garde la 1re ligne seulement — les messages SQL complets contiennent la requête.
        return message.lines().findFirst().orElse(message);
    }
}
