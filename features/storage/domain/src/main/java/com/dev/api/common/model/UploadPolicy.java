package com.dev.api.common.model;

import java.util.Map;

/**
 * Ce que {@code FileService} accepte.
 *
 * @param extensionsByContentType liste blanche : type MIME → extension stockée (ex. {@code image/png → png})
 * @param maxBytes                taille maximale d'un fichier
 */
public record UploadPolicy(Map<String, String> extensionsByContentType, long maxBytes) {

    public UploadPolicy {
        extensionsByContentType = Map.copyOf(extensionsByContentType);
    }

    /** Images courantes + PDF, 10 Mo. Pas de SVG ni d'HTML : ils peuvent porter du script. */
    public static UploadPolicy imagesAndPdf() {
        return new UploadPolicy(Map.of(
                "image/png", "png",
                "image/jpeg", "jpg",
                "image/webp", "webp",
                "application/pdf", "pdf"), 10 * 1024 * 1024);
    }
}
