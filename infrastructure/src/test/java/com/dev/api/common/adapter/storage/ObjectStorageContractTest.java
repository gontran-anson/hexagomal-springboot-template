package com.dev.api.common.adapter.storage;

import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.model.ObjectInfo;
import com.dev.api.common.model.StoredObject;
import com.dev.api.common.port.spi.ObjectStoragePort;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Le contrat de {@link ObjectStoragePort}, joué contre <b>chaque</b> driver : le code métier doit pouvoir
 * passer du disque local à S3 sans voir la différence. Un nouveau driver = une sous-classe de ce test.
 */
abstract class ObjectStorageContractTest {

    protected abstract ObjectStoragePort storage();

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void put_then_get_returns_content_and_metadata() {
        storage().put("docs/hello.txt", bytes("hello"), "text/plain");

        try (StoredObject object = storage().get("docs/hello.txt").orElseThrow()) {
            assertThat(object.readAllBytes()).isEqualTo(bytes("hello"));
            assertThat(object.info().key()).isEqualTo("docs/hello.txt");
            assertThat(object.info().size()).isEqualTo(5);
            assertThat(object.info().contentType()).startsWith("text/plain");
        }
    }

    @Test
    void put_overwrites() {
        storage().put("a.txt", bytes("one"), "text/plain");
        storage().put("a.txt", bytes("two!"), "text/plain");

        assertThat(storage().head("a.txt")).map(ObjectInfo::size).contains(4L);
    }

    @Test
    void missing_object_is_empty_not_an_error() {
        assertThat(storage().get("nope.txt")).isEmpty();
        assertThat(storage().head("nope.txt")).isEmpty();
        assertThat(storage().exists("nope.txt")).isFalse();
    }

    @Test
    void delete_is_idempotent() {
        storage().put("gone.txt", bytes("x"), "text/plain");

        storage().delete("gone.txt");
        storage().delete("gone.txt");

        assertThat(storage().exists("gone.txt")).isFalse();
    }

    @Test
    void list_returns_objects_under_prefix_sorted_by_key() {
        storage().put("img/b.png", bytes("b"), "image/png");
        storage().put("img/a.png", bytes("a"), "image/png");
        storage().put("img/sub/c.png", bytes("c"), "image/png");
        storage().put("other/d.png", bytes("d"), "image/png");

        assertThat(storage().list("img/")).extracting(ObjectInfo::key)
                .containsExactly("img/a.png", "img/b.png", "img/sub/c.png");
        assertThat(storage().list("")).hasSize(4);
    }

    @Test
    void copy_and_move() {
        storage().put("src.txt", bytes("data"), "text/plain");

        storage().copy("src.txt", "copy.txt");
        storage().move("src.txt", "moved/dst.txt");

        assertThat(storage().get("copy.txt").orElseThrow().readAllBytes()).isEqualTo(bytes("data"));
        assertThat(storage().get("moved/dst.txt").orElseThrow().readAllBytes()).isEqualTo(bytes("data"));
        assertThat(storage().exists("src.txt")).isFalse();
    }

    @Test
    void copy_of_missing_source_is_not_found() {
        assertThatThrownBy(() -> storage().copy("missing.txt", "x.txt")).isInstanceOf(NotFoundException.class);
    }

    @Test
    void unsafe_keys_are_refused() {
        assertThatThrownBy(() -> storage().put("../escape.txt", bytes("x"), "text/plain"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage().get("/abs.txt")).isInstanceOf(IllegalArgumentException.class);
    }
}
