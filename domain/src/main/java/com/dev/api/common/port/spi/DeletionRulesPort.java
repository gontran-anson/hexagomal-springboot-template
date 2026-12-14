package com.dev.api.common.port.spi;

import java.util.UUID;

/**
 * Port SPI : supprimer un élément en appliquant d'abord les règles {@code OnDelete} déclarées pour son modèle
 * (cascade, refus, liens retirés), le tout dans une seule transaction. Tout service généré passe par lui :
 * <pre>{@code
 * deletions.delete("Post", id, () -> posts.deleteById(id));
 * }</pre>
 * Tests unitaires : {@code (model, id, deletion) -> deletion.run()} (aucune règle).
 */
@FunctionalInterface
public interface DeletionRulesPort {

    void delete(String model, UUID id, Runnable deletion);
}
