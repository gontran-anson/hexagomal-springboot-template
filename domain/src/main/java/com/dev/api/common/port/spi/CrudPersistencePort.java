package com.dev.api.common.port.spi;

import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;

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

    /** Ordre stable garanti par l'implémentation (sinon les pages se chevauchent). */
    Page<T> findAll(PageQuery query);

    boolean existsById(ID id);

    /**
     * Suppression logique : l'élément disparaît de toutes les lectures de ce port, mais reste en base ; ce qui le
     * référençait garde sa référence. Une nouvelle référence vers lui est refusée ({@code existsById} → false).
     */
    void deleteById(ID id);
}
