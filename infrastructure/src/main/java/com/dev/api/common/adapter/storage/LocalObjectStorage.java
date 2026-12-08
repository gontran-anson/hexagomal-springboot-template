package com.dev.api.common.adapter.storage;

import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.model.ObjectInfo;
import com.dev.api.common.model.ObjectKey;
import com.dev.api.common.model.StoredObject;
import com.dev.api.common.port.spi.ObjectStoragePort;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * {@link ObjectStoragePort} sur un dossier du disque ({@code app.storage.driver: local}). La clé devient un chemin
 * sous la racine.
 *
 * Écriture <b>atomique</b> : le contenu va d'abord dans un fichier caché temporaire, puis est renommé — un lecteur
 * ne voit jamais un fichier à moitié écrit.
 *
 * Convient au développement et à une instance unique. Plusieurs instances → un stockage partagé ({@code s3}).
 */
public final class LocalObjectStorage implements ObjectStoragePort {

    // ponytail: type MIME déduit de l'extension, pas mémorisé à l'écriture. Fichier de métadonnées à côté si besoin.
    private static final Map<String, String> EXTRA_TYPES = Map.of(
            "webp", "image/webp", "json", "application/json", "pdf", "application/pdf", "csv", "text/csv");

    private final Path root;

    public LocalObjectStorage(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public void put(String key, InputStream content, long size, String contentType) {
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Path temp = target.resolveSibling(".tmp-" + UUID.randomUUID());
            try {
                Files.copy(content, temp, StandardCopyOption.REPLACE_EXISTING);
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public Optional<StoredObject> get(String key) {
        Optional<ObjectInfo> info = head(key);
        if (info.isEmpty()) return Optional.empty();
        try {
            return Optional.of(new StoredObject(info.get(), Files.newInputStream(resolve(key))));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public Optional<ObjectInfo> head(String key) {
        Path file = resolve(key);
        try {
            BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
            if (!attributes.isRegularFile()) return Optional.empty();
            return Optional.of(new ObjectInfo(key, attributes.size(), contentTypeOf(key), attributes.lastModifiedTime().toInstant()));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public List<ObjectInfo> list(String prefix) {
        ObjectKey.validatePrefix(prefix);
        // On ne parcourt que le dossier le plus profond désigné par le préfixe.
        int slash = prefix.lastIndexOf('/');
        Path start = slash < 0 ? root : root.resolve(prefix.substring(0, slash));
        if (!Files.isDirectory(start)) return List.of();

        try (Stream<Path> files = Files.walk(start)) {
            return files
                    .filter(Files::isRegularFile)
                    .filter(p -> !p.getFileName().toString().startsWith("."))
                    .map(p -> root.relativize(p).toString().replace('\\', '/'))
                    .filter(k -> k.startsWith(prefix))
                    .sorted()
                    .map(k -> head(k).map(i -> new ObjectInfo(k, i.size(), null, i.lastModified())))
                    .flatMap(Optional::stream)
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void copy(String from, String to) {
        Path source = resolve(from);
        if (!Files.isRegularFile(source)) throw new NotFoundException("object", from);
        try (InputStream in = Files.newInputStream(source)) {
            put(to, in, Files.size(source), contentTypeOf(to));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public Optional<URI> temporaryUrl(String key, Duration validity) {
        return Optional.empty();
    }

    /** Défense en profondeur : même avec une clé forgée, on ne sort jamais de la racine. */
    private Path resolve(String key) {
        Path file = root.resolve(ObjectKey.validate(key)).normalize();
        if (!file.startsWith(root) || file.equals(root)) throw new IllegalArgumentException("invalid object key: " + key);
        return file;
    }

    private static String contentTypeOf(String key) {
        String extension = key.substring(key.lastIndexOf('.') + 1).toLowerCase();
        String type = EXTRA_TYPES.getOrDefault(extension, URLConnection.getFileNameMap().getContentTypeFor(key));
        return type != null ? type : "application/octet-stream";
    }

}
