package com.dev.api.common.port.api;

import com.dev.api.common.model.StoredObject;
import com.dev.api.common.model.UploadedFile;

import java.net.URI;
import java.time.Duration;
import java.util.Optional;

/**
 * Port API (entrant) : manipuler les fichiers envoyés par les clients. Implémenté par {@code FileService}.
 *
 * Utilisable par les contrôleurs ({@code FileController}) <b>et</b> par les services des autres modules
 * (ex. une photo de profil : {@code files.upload(file, "avatars")}).
 */
public interface FileServicePort {

    /**
     * Vérifie le fichier (type autorisé, contenu conforme au type annoncé, taille) puis le stocke sous
     * {@code <folder>/<uuid>.<ext>}. Le nom d'origine n'est jamais utilisé pour la clé.
     *
     * @param folder dossier logique, ex. {@code "uploads"}, {@code "avatars/2026"} (minuscules, chiffres, tirets)
     * @return la clé du fichier stocké (à conserver en base)
     */
    String upload(UploadedFile file, String folder);

    /** Le fichier et son contenu (flux à fermer). Clé inconnue ou invalide → {@code NotFoundException}. */
    StoredObject download(String key);

    /** URL de lecture temporaire à donner au navigateur (stockage S3), ou vide (stockage local : servir via {@link #download}). */
    Optional<URI> temporaryUrl(String key, Duration validity);

    /** Supprime le fichier. Une clé absente n'est pas une erreur. */
    void delete(String key);
}
