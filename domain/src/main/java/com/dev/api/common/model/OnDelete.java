package com.dev.api.common.model;

import com.dev.api.common.exception.ConflictException;

import java.util.Collection;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Ce qui se passe, avant sa suppression, pour ce qui dépend d'un {@code model} (ADR-0012). Déclarée par une
 * relation ({@code ./hexa relation:add … --on-delete=cascade|restrict}, ou une table pivot), en {@code @Bean} ;
 * appliquée par {@code DeletionRulesPort}, dans la même transaction que la suppression.
 *
 * @param model  le modèle supprimé, ex. {@code "Post"}
 * @param before l'action, reçoit l'identifiant de l'élément supprimé
 */
public record OnDelete(String model, Consumer<UUID> before) {

    /** Supprime aussi chaque enfant, par {@code delete} (ses propres règles s'appliquent à leur tour). */
    public static OnDelete cascade(String model, Function<UUID, Collection<UUID>> children, Consumer<UUID> delete) {
        return new OnDelete(model, id -> children.apply(id).forEach(delete));
    }

    /** Refuse la suppression (409) tant qu'il reste des {@code what}. */
    public static OnDelete restrict(String model, String what, Predicate<UUID> hasChildren) {
        return new OnDelete(model, id -> {
            if (hasChildren.test(id)) throw new ConflictException(model + " " + id + " still has " + what);
        });
    }
}
