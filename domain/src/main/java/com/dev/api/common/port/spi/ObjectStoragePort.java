package com.dev.api.common.port.spi;

import com.dev.api.common.model.ObjectInfo;
import com.dev.api.common.model.StoredObject;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Port SPI (sortant) : un stockage d'objets binaires adressés par clé, <b>quelle que soit la technologie</b>.
 *
 * Adaptateurs fournis (choix par {@code app.storage.driver}) :
 * <ul>
 *   <li>{@code local} — dossier du disque ({@code LocalObjectStorage}) ;</li>
 *   <li>{@code s3} — tout service compatible S3 : AWS S3, MinIO, RustFS, Cloudflare R2… ({@code S3ObjectStorage}).</li>
 * </ul>
 * Le comportement est identique d'un adaptateur à l'autre : un même test de contrat les vérifie tous
 * ({@code ObjectStorageContractTest}).
 *
 * Clés : chemins relatifs avec {@code /} ({@code avatars/2026/3f2a.png}), validés par {@link com.dev.api.common.model.ObjectKey}.
 */
public interface ObjectStoragePort {

    /** Écrit (ou remplace) l'objet. {@code size} est la taille exacte du flux en octets. */
    void put(String key, InputStream content, long size, String contentType);

    default void put(String key, byte[] content, String contentType) {
        put(key, new ByteArrayInputStream(content), content.length, contentType);
    }

    /** L'objet et son contenu, ou vide s'il n'existe pas. <b>L'appelant ferme</b> le {@link StoredObject}. */
    Optional<StoredObject> get(String key);

    /** Les métadonnées seules (taille, type, date), sans lire le contenu. */
    Optional<ObjectInfo> head(String key);

    default boolean exists(String key) {
        return head(key).isPresent();
    }

    /** Supprime l'objet. Une clé absente n'est pas une erreur. */
    void delete(String key);

    /**
     * <b>Tous</b> les objets dont la clé commence par {@code prefix} (la pagination du stockage est à la
     * charge de l'adaptateur). Un préfixe sans objet donne une liste vide. Triés par clé.
     */
    List<ObjectInfo> list(String prefix);

    /** Copie {@code from} vers {@code to} (écrase {@code to}). {@code from} absent → {@code NotFoundException}. */
    void copy(String from, String to);

    default void move(String from, String to) {
        copy(from, to);
        delete(from);
    }

    /**
     * URL de lecture <b>temporaire</b> (présignée) à donner à un navigateur, ou vide si l'adaptateur ne sait
     * pas en produire (stockage local) — l'appelant sert alors le fichier lui-même.
     */
    Optional<URI> temporaryUrl(String key, Duration validity);
}
