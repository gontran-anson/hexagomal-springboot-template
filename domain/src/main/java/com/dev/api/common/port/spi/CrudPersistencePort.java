package com.dev.api.common.port.spi;

import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Port SPI (sortant) générique de persistance : les opérations que tout dépôt sait faire.
 *
 * Un port de persistance métier l'étend et ajoute ses requêtes propres :
 * <pre>{@code
 * public interface UserPersistencePort extends CrudPersistencePort<User, UUID> {
 *     boolean existsByEmail(String email);
 * }
 * }</pre>
 * Adaptateur JPA prêt à l'emploi : {@code JpaCrudAdapter} (infrastructure).
 */
public interface CrudPersistencePort<T, ID> {

    /** Crée ou remplace. Retourne l'état persisté. Contrainte violée → {@code ConflictException}. */
    T save(T entity);

    Optional<T> findById(ID id);

    /**
     * Plusieurs éléments d'un coup (inconnus et supprimés ignorés, ordre quelconque) : pour charger une relation
     * en lot plutôt qu'une requête par élément. {@code JpaCrudAdapter} le fait en une requête.
     */
    default List<T> findAllByIds(Collection<ID> ids) {
        return ids.stream().distinct().map(this::findById).flatMap(Optional::stream).toList();
    }

    /** Ordre stable garanti par l'implémentation (sinon les pages se chevauchent). */
    Page<T> findAll(PageQuery query);

    boolean existsById(ID id);

    /**
     * Suppression logique : l'élément disparaît de toutes les lectures de ce port, mais reste en base ; ce qui le
     * référençait garde sa référence. Une nouvelle référence vers lui est refusée ({@code existsById} → false).
     */
    void deleteById(ID id);
}
