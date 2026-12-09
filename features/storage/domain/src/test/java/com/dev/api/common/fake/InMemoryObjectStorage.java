package com.dev.api.common.fake;

import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.model.ObjectInfo;
import com.dev.api.common.model.ObjectKey;
import com.dev.api.common.model.StoredObject;
import com.dev.api.common.port.spi.ObjectStoragePort;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Faux {@link ObjectStoragePort} en mémoire pour les tests unitaires du domaine. {@code objects} est inspectable. */
public class InMemoryObjectStorage implements ObjectStoragePort {

    public record Entry(byte[] content, String contentType) {}

    public final Map<String, Entry> objects = new TreeMap<>();

    @Override
    public void put(String key, InputStream content, long size, String contentType) {
        try {
            objects.put(ObjectKey.validate(key), new Entry(content.readAllBytes(), contentType));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public Optional<StoredObject> get(String key) {
        return head(key).map(info -> new StoredObject(info, new ByteArrayInputStream(objects.get(key).content())));
    }

    @Override
    public Optional<ObjectInfo> head(String key) {
        Entry entry = objects.get(ObjectKey.validate(key));
        return entry == null ? Optional.empty()
                : Optional.of(new ObjectInfo(key, entry.content().length, entry.contentType(), Instant.EPOCH));
    }

    @Override
    public void delete(String key) {
        objects.remove(ObjectKey.validate(key));
    }

    @Override
    public List<ObjectInfo> list(String prefix) {
        return objects.keySet().stream().filter(k -> k.startsWith(prefix)).map(k -> head(k).orElseThrow()).toList();
    }

    @Override
    public void copy(String from, String to) {
        Entry entry = objects.get(ObjectKey.validate(from));
        if (entry == null) throw new NotFoundException("object", from);
        objects.put(ObjectKey.validate(to), entry);
    }

    @Override
    public Optional<URI> temporaryUrl(String key, Duration validity) {
        return Optional.empty();
    }
}
