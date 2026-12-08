package com.dev.api.common.adapter.storage;

import com.dev.api.common.port.spi.ObjectStoragePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class LocalObjectStorageTest extends ObjectStorageContractTest {

    @TempDir
    Path root;

    private LocalObjectStorage storage;

    @BeforeEach
    void setUp() {
        storage = new LocalObjectStorage(root);
    }

    @Override
    protected ObjectStoragePort storage() {
        return storage;
    }

    @Test
    void no_temporary_url_on_local_disk() {
        storage.put("a.txt", new byte[]{1}, "text/plain");

        assertThat(storage.temporaryUrl("a.txt", Duration.ofMinutes(5))).isEmpty();
    }
}
