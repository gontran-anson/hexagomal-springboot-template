package com.dev.api.common.adapter.persistence;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * La recherche {@code ?q=} de cette entité passe par l'index plein texte de la base (PostgreSQL, MySQL, MariaDB) :
 * mots qui commencent par ceux cherchés, rapide sur de gros volumes. Ailleurs : {@code LIKE '%…%'}.
 *
 * Posée par {@code ./hexa search:index <Modèle>}, avec les migrations de l'index (db/vendor/&lt;base&gt;/) : l'index
 * couvre exactement les champs cherchés, dans le même ordre.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface FullTextSearch {
}
