package com.dev.api.common.model;

import java.security.SecureRandom;
import java.util.UUID;

/**
 * Identifiants des enregistrements : UUID version 7 (RFC 9562). Les 48 premiers bits sont l'heure de création
 * (millisecondes) : les ids se suivent dans l'ordre de création, ce qui garde les index de clé primaire compacts
 * (insertions en fin d'index), là où un UUID aléatoire (v4) les éparpille. Le reste est aléatoire (74 bits).
 *
 * Pour un secret (jeton, clé), garder {@link UUID#randomUUID()} : un v7 révèle sa date de création.
 */
public final class Uuids {

    private static final SecureRandom RANDOM = new SecureRandom();

    private Uuids() {
    }

    // ponytail: ordre garanti à la milliseconde près, pas dans une même milliseconde (compteur RFC 9562 §6.2 si besoin)
    public static UUID v7() {
        long millis = System.currentTimeMillis();
        long high = (millis << 16) | 0x7000L | (RANDOM.nextInt() & 0x0FFFL);             // heure, version 7, 12 bits
        long low = (RANDOM.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;      // variante RFC, 62 bits
        return new UUID(high, low);
    }
}
