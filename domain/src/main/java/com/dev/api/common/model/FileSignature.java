package com.dev.api.common.model;

import java.util.Arrays;
import java.util.Map;

/**
 * Vérifie que les premiers octets d'un fichier correspondent au type annoncé (« magic numbers ») :
 * un fichier HTML renommé {@code photo.png} et annoncé {@code image/png} est refusé.
 *
 * Types sans signature connue ici : acceptés (la liste blanche de {@link UploadPolicy} reste le premier filtre).
 * Ajouter une signature = une ligne dans {@link #SIGNATURES}.
 */
public final class FileSignature {

    /** Octets nécessaires pour reconnaître tous les types ci-dessous. */
    public static final int HEADER_SIZE = 12;

    private static final Map<String, byte[][]> SIGNATURES = Map.of(
            "image/png", new byte[][]{{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}},
            "image/jpeg", new byte[][]{{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}},
            "image/gif", new byte[][]{{'G', 'I', 'F', '8'}},
            "application/pdf", new byte[][]{{'%', 'P', 'D', 'F', '-'}});

    private FileSignature() {
    }

    public static boolean matches(String contentType, byte[] header) {
        if ("image/webp".equals(contentType)) {
            // RIFF....WEBP
            return header.length >= 12 && startsWith(header, new byte[]{'R', 'I', 'F', 'F'})
                    && Arrays.equals(Arrays.copyOfRange(header, 8, 12), new byte[]{'W', 'E', 'B', 'P'});
        }
        byte[][] signatures = SIGNATURES.get(contentType);
        if (signatures == null) return true;
        for (byte[] signature : signatures) {
            if (startsWith(header, signature)) return true;
        }
        return false;
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        return data.length >= prefix.length && Arrays.equals(Arrays.copyOf(data, prefix.length), prefix);
    }
}
