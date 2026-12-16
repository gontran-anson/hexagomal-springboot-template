package com.dev.api.common.adapter.persistence;

import com.dev.api.common.exception.ConflictException;
import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;
import com.dev.api.common.port.spi.CrudPersistencePort;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.ArrayList;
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

    /**
     * Contrainte violée (unicité, clé étrangère…) ou version périmée ({@code @Version}) → {@link ConflictException}
     * (409) plutôt qu'une erreur 500. Écrit tout de suite ({@code flush}) : l'erreur sort ici, et la version
     * renvoyée est la nouvelle.
     */
    @Override
    public M save(M model) {
        try {
            return toModel(jpa.saveAndFlush(toEntity(model)));
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("data integrity violation: " + rootMessage(e));
        } catch (OptimisticLockingFailureException e) {
            throw new ConflictException("modified concurrently: read it again, then retry");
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

    /** Filtres de {@code query} : le repository Spring Data doit aussi étendre {@link JpaSpecificationExecutor}. */
    @Override
    @SuppressWarnings("unchecked")
    public Page<M> findAll(PageQuery query) {
        if (query.filters().isEmpty()) return page(query, jpa::findAll);
        if (!(jpa instanceof JpaSpecificationExecutor<?> specifications)) {
            throw new IllegalStateException(jpa + " : filtres demandés, mais le repository n'étend pas JpaSpecificationExecutor");
        }
        return page(query, p -> ((JpaSpecificationExecutor<E>) specifications).findAll(where(query.filters()), p));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <E> Specification<E> where(List<PageQuery.Filter> filters) {
        return (root, criteria, cb) -> cb.and(filters.stream().map(f -> {
            if (f.operator() == PageQuery.Operator.SEARCH) {
                SearchFunctions.Style style = SearchFunctions.style(cb);
                String terms = SearchFunctions.terms(f.values().get(0).toString(), style);
                if (terms != null && style != SearchFunctions.Style.NONE && root.getJavaType().isAnnotationPresent(FullTextSearch.class)
                        && f.fields().size() <= SearchFunctions.MAX_FIELDS) {
                    List<Expression<?>> args = new ArrayList<>(f.fields().stream().<Expression<?>>map(root::get).toList());
                    args.add(cb.literal(terms));
                    return cb.isTrue(cb.function("search_match_" + f.fields().size(), Boolean.class, args.toArray(Expression[]::new)));
                }
                String pattern = "%" + f.values().get(0).toString().toLowerCase(java.util.Locale.ROOT)
                        .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                return cb.or(f.fields().stream()
                        .map(name -> cb.like(cb.function("search_lower", String.class, root.get(name)), pattern, '\\'))
                        .toArray(Predicate[]::new));   // search_lower : aussi sur un texte long (SearchFunctions)
            }
            Expression<Comparable> field = root.get(f.field());
            Comparable value = (Comparable) f.values().get(0);
            return switch (f.operator()) {
                case IN -> field.in(f.values());
                case GTE -> cb.greaterThanOrEqualTo(field, value);
                case LTE -> cb.lessThanOrEqualTo(field, value);
                case SEARCH -> throw new IllegalStateException("traité plus haut");
            };
        }).toArray(Predicate[]::new));
    }

    /**
     * Une page d'une requête Spring Data, dans l'ordre demandé puis l'ordre stable de {@link #findAll} :
     * {@code page(query, p -> repository.findByAuthorIdIn(ids, p))}.
     */
    protected Page<M> page(PageQuery query, Function<Pageable, org.springframework.data.domain.Page<E>> fetch) {
        Sort sort = Sort.by(query.sort().stream()
                .map(o -> o.descending() ? Sort.Order.desc(o.field()) : Sort.Order.asc(o.field())).toList()).and(STABLE_ORDER);
        var result = fetch.apply(PageRequest.of(query.page(), query.size(), sort));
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
