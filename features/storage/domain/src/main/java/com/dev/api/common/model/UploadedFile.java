package com.dev.api.common.model;

import java.io.InputStream;

/**
 * Un fichier reçu d'un client, indépendant de la technologie d'entrée ({@code MultipartFile}, message…).
 *
 * @param originalName nom donné par le client — <b>information seulement</b>, jamais utilisé comme clé ni chemin
 * @param contentType  type MIME <b>annoncé</b> par le client (vérifié contre le contenu par {@code FileService})
 * @param size         taille en octets
 */
public record UploadedFile(String originalName, String contentType, long size, InputStream content) {
}
