package com.dev.api.common.service;

import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.model.FileSignature;
import com.dev.api.common.model.StoredObject;
import com.dev.api.common.model.UploadPolicy;
import com.dev.api.common.model.UploadedFile;
import com.dev.api.common.port.api.FileServicePort;
import com.dev.api.common.port.spi.ObjectStoragePort;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Implémente {@link FileServicePort} au-dessus de n'importe quel {@link ObjectStoragePort} (disque, S3, MinIO…).
 *
 * Sécurité — le client ne choisit <b>rien</b> de ce qui touche au stockage :
 * <ul>
 *   <li>clé = {@code <folder>/<uuid>.<ext>} : le nom d'origine est ignoré (pas de {@code ../}) ;</li>
 *   <li>extension déduite du type MIME, type limité à la liste blanche de {@link UploadPolicy} ;</li>
 *   <li>contenu vérifié : les premiers octets doivent correspondre au type annoncé ({@link FileSignature}) ;</li>
 *   <li>en lecture, toute clé qui n'a pas la forme produite ici est traitée comme inexistante.</li>
 * </ul>
 */
public final class FileService implements FileServicePort {

    private static final Pattern FOLDER = Pattern.compile("[a-z0-9][a-z0-9-]*(/[a-z0-9][a-z0-9-]*)*");
    private static final Pattern KEY = Pattern.compile(
            "([a-z0-9][a-z0-9-]*/)*[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.[a-z0-9]+");

    private final ObjectStoragePort storage;
    private final UploadPolicy policy;

    public FileService(ObjectStoragePort storage, UploadPolicy policy) {
        this.storage = storage;
        this.policy = policy;
    }

    @Override
    public String upload(UploadedFile file, String folder) {
        if (!FOLDER.matcher(folder).matches()) throw new IllegalArgumentException("invalid folder: " + folder);
        if (file.size() <= 0) throw new BusinessRuleException("file is empty");
        if (file.size() > policy.maxBytes()) {
            throw new BusinessRuleException("file too large: " + file.size() + " bytes (max " + policy.maxBytes() + ")");
        }

        String type = normalize(file.contentType());
        String extension = policy.extensionsByContentType().get(type);
        if (extension == null) {
            throw new BusinessRuleException("unsupported file type '" + file.contentType() + "', allowed: "
                    + new TreeSet<>(policy.extensionsByContentType().keySet()));
        }

        InputStream content = new BufferedInputStream(file.content());
        if (!FileSignature.matches(type, peek(content))) {
            throw new BusinessRuleException("file content does not match its declared type '" + type + "'");
        }

        String key = folder + "/" + UUID.randomUUID() + "." + extension;
        storage.put(key, content, file.size(), type);
        return key;
    }

    @Override
    public StoredObject download(String key) {
        if (key == null || !KEY.matcher(key).matches()) throw new NotFoundException("file", key);
        return storage.get(key).orElseThrow(() -> new NotFoundException("file", key));
    }

    @Override
    public Optional<URI> temporaryUrl(String key, Duration validity) {
        if (key == null || !KEY.matcher(key).matches()) throw new NotFoundException("file", key);
        return storage.temporaryUrl(key, validity);
    }

    @Override
    public void delete(String key) {
        if (key != null && KEY.matcher(key).matches()) storage.delete(key);
    }

    /** Lit les premiers octets sans les consommer. */
    private static byte[] peek(InputStream content) {
        try {
            content.mark(FileSignature.HEADER_SIZE);
            byte[] header = content.readNBytes(FileSignature.HEADER_SIZE);
            content.reset();
            return header;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** {@code "Image/PNG; charset=x"} → {@code "image/png"}. */
    private static String normalize(String contentType) {
        if (contentType == null) return "";
        int params = contentType.indexOf(';');
        return (params < 0 ? contentType : contentType.substring(0, params)).trim().toLowerCase(Locale.ROOT);
    }
}
