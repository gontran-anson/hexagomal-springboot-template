package com.dev.api.common.adapter.storage;

import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.model.ObjectInfo;
import com.dev.api.common.model.ObjectKey;
import com.dev.api.common.model.StoredObject;
import com.dev.api.common.port.spi.ObjectStoragePort;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * {@link ObjectStoragePort} sur un service compatible S3 ({@code app.storage.driver: s3}) : AWS S3, MinIO, RustFS,
 * Cloudflare R2, Garage… Seule la configuration change (endpoint, path-style), pas le code.
 *
 * {@link #list} suit la pagination S3 jusqu'au bout : S3 rend au plus 1 000 clés par appel, sans signaler
 * qu'il en reste ; s'arrêter à la première page ferait croire à l'appelant qu'il n'y a rien d'autre.
 */
public final class S3ObjectStorage implements ObjectStoragePort {

    private final S3Client s3;
    private final S3Presigner presigner;
    private final String bucket;

    public S3ObjectStorage(S3Client s3, S3Presigner presigner, String bucket) {
        this.s3 = s3;
        this.presigner = presigner;
        this.bucket = bucket;
    }

    @Override
    public void put(String key, InputStream content, long size, String contentType) {
        s3.putObject(r -> r.bucket(bucket).key(ObjectKey.validate(key)).contentType(contentType).contentLength(size),
                RequestBody.fromInputStream(content, size));
    }

    @Override
    public Optional<StoredObject> get(String key) {
        try {
            ResponseInputStream<GetObjectResponse> object = s3.getObject(r -> r.bucket(bucket).key(ObjectKey.validate(key)));
            GetObjectResponse meta = object.response();
            return Optional.of(new StoredObject(
                    new ObjectInfo(key, meta.contentLength(), typeOrDefault(meta.contentType()), meta.lastModified()), object));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<ObjectInfo> head(String key) {
        try {
            HeadObjectResponse meta = s3.headObject(r -> r.bucket(bucket).key(ObjectKey.validate(key)));
            return Optional.of(new ObjectInfo(key, meta.contentLength(), typeOrDefault(meta.contentType()), meta.lastModified()));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) return Optional.empty();
            throw e;
        }
    }

    @Override
    public void delete(String key) {
        s3.deleteObject(r -> r.bucket(bucket).key(ObjectKey.validate(key)));
    }

    @Override
    public List<ObjectInfo> list(String prefix) {
        ObjectKey.validatePrefix(prefix);
        return s3.listObjectsV2Paginator(r -> r.bucket(bucket).prefix(prefix))
                .contents().stream()
                .map(o -> new ObjectInfo(o.key(), o.size(), null, o.lastModified()))
                .sorted(Comparator.comparing(ObjectInfo::key))
                .toList();
    }

    @Override
    public void copy(String from, String to) {
        if (head(from).isEmpty()) throw new NotFoundException("object", from);
        s3.copyObject(r -> r.sourceBucket(bucket).sourceKey(from).destinationBucket(bucket).destinationKey(ObjectKey.validate(to)));
    }

    @Override
    public Optional<URI> temporaryUrl(String key, Duration validity) {
        try {
            return Optional.of(presigner.presignGetObject(r -> r
                    .signatureDuration(validity)
                    .getObjectRequest(g -> g.bucket(bucket).key(ObjectKey.validate(key)))).url().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String typeOrDefault(String contentType) {
        return contentType != null ? contentType : "application/octet-stream";
    }
}
