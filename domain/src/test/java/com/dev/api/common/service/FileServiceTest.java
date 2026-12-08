package com.dev.api.common.service;

import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.fake.InMemoryObjectStorage;
import com.dev.api.common.model.StoredObject;
import com.dev.api.common.model.UploadPolicy;
import com.dev.api.common.model.UploadedFile;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileServiceTest {

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4};

    private final InMemoryObjectStorage storage = new InMemoryObjectStorage();
    private final FileService files = new FileService(storage,
            new UploadPolicy(Map.of("image/png", "png", "application/pdf", "pdf"), 100));

    @Test
    void an_uploaded_file_gets_a_generated_key_in_its_folder_and_can_be_read_back() {
        String key = files.upload(file("../../evil.png", "Image/PNG; charset=binary", PNG), "avatars/2026");

        assertThat(key).matches("avatars/2026/[0-9a-f-]{36}\\.png");
        try (StoredObject read = files.download(key)) {
            assertThat(read.info().contentType()).isEqualTo("image/png");
            assertThat(read.readAllBytes()).isEqualTo(PNG);
        }
    }

    @Test
    void a_type_outside_the_allow_list_is_refused_and_nothing_is_stored() {
        assertThatThrownBy(() -> files.upload(file("x.svg", "image/svg+xml", "<svg onload=alert(1)>".getBytes()), "uploads"))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("image/svg+xml");
        assertThatThrownBy(() -> files.upload(file("x", null, PNG), "uploads")).isInstanceOf(BusinessRuleException.class);
        assertThat(storage.objects).isEmpty();
    }

    @Test
    void content_that_does_not_match_its_declared_type_is_refused() {
        assertThatThrownBy(() -> files.upload(file("photo.png", "image/png", "<html><script>".getBytes()), "uploads"))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("does not match");
        assertThat(storage.objects).isEmpty();
    }

    @Test
    void empty_and_too_large_files_are_refused() {
        assertThatThrownBy(() -> files.upload(file("a.png", "image/png", new byte[0]), "uploads"))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("empty");
        assertThatThrownBy(() -> files.upload(file("a.png", "image/png", new byte[101]), "uploads"))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("too large");
    }

    @Test
    void a_key_not_produced_by_upload_never_reaches_the_storage() {
        storage.objects.put("secret.txt", new InMemoryObjectStorage.Entry(new byte[0], "text/plain"));

        assertThatThrownBy(() -> files.download("secret.txt")).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> files.download("../etc/00000000-0000-0000-0000-000000000000.png")).isInstanceOf(NotFoundException.class);
        files.delete("secret.txt");
        assertThat(storage.objects).containsKey("secret.txt");
    }

    @Test
    void an_unknown_file_is_not_found_and_deleting_it_is_harmless() {
        String missing = "uploads/00000000-0000-0000-0000-000000000000.png";
        assertThatThrownBy(() -> files.download(missing)).isInstanceOf(NotFoundException.class);
        files.delete(missing);
    }

    @Test
    void a_folder_cannot_escape() {
        assertThatThrownBy(() -> files.upload(file("a.png", "image/png", PNG), "../x")).isInstanceOf(IllegalArgumentException.class);
    }

    private static UploadedFile file(String name, String type, byte[] content) {
        return new UploadedFile(name, type, content.length, new ByteArrayInputStream(content));
    }
}
