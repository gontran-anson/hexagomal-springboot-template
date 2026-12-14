package com.dev.api.common.controller;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Une relation d'un modèle {@code M}, incluse dans ses réponses par {@code ?include=<name>} (ADR-0012). Un
 * {@code @Component} par relation, généré par {@code ./hexa relation:add} : {@code <M>Includes} les trouve seul.
 *
 * @param <M> le modèle qui porte la relation
 */
public interface Relation<M> {

    /** Le nom dans {@code ?include=} et dans la réponse JSON, ex. {@code comments}. */
    String name();

    /** Toujours incluse, même sans {@code ?include=} (relation « prévue par le DTO »). */
    default boolean preloaded() {
        return false;
    }

    /**
     * La valeur de la relation pour chaque modèle (clé : son identifiant), chargée <b>en lot</b> : une requête pour
     * toute la page, jamais une par modèle.
     *
     * @param nested les sous-relations demandées ({@code comments.author} → {@code author})
     */
    Map<UUID, ?> load(List<M> models, Include nested);
}
