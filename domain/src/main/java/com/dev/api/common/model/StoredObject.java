package com.dev.api.common.model;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/** Un objet lu depuis le stockage : ses métadonnées et son contenu. <b>À fermer</b> (try-with-resources). */
public record StoredObject(ObjectInfo info, InputStream content) implements AutoCloseable {

    public byte[] readAllBytes() {
        try (InputStream in = content) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() {
        try {
            content.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
