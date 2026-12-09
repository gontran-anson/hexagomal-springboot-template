package com.dev.api.common.model;

import java.util.regex.Pattern;

/**
 * Règles d'une clé de stockage, appliquées par <b>tous</b> les adaptateurs : une clé ne peut jamais désigner
 * autre chose qu'un objet du stockage (pas de {@code ..}, pas de chemin absolu, pas de caractère exotique).
 */
public final class ObjectKey {

    /** Segments séparés par {@code /} ; aucun segment ne commence par un point (ni {@code ..}, ni fichier caché). */
    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9._-]*(/[A-Za-z0-9_-][A-Za-z0-9._-]*)*");

    private ObjectKey() {
    }

    /** Rend la clé si elle est valide, lève {@link IllegalArgumentException} sinon. */
    public static String validate(String key) {
        if (key == null || key.length() > 1024 || !VALID.matcher(key).matches()) {
            throw new IllegalArgumentException("invalid object key: " + key);
        }
        return key;
    }

    /** Préfixe de liste : vide, ou une clé valide (avec ou sans {@code /} final). */
    public static String validatePrefix(String prefix) {
        if (prefix == null || prefix.isEmpty()) return "";
        validate(prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix);
        return prefix;
    }
}
