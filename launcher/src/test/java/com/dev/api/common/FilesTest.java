package com.dev.api.common;

import com.dev.api.FunctionalTest;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class FilesTest extends FunctionalTest {

    private static final String BOUNDARY = "----test-boundary";
    /** Signature PNG (« magic bytes ») : le serveur vérifie que le contenu correspond au type déclaré. */
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 0x0D, 'r', 'e', 's', 't'};

    @Test
    void an_uploaded_file_can_be_downloaded_then_deleted() throws Exception {
        Reply uploaded = upload("photo.png", "image/png", PNG);

        assertThat(uploaded.status()).isEqualTo(201);
        String url = uploaded.body().get("url").asString();
        assertThat(url).matches("/files/uploads/[0-9a-f-]{36}\\.png");
        assertThat(uploaded.body().get("key").asString()).isEqualTo(url.substring("/files/".length()));
        assertThat(uploaded.raw().headers().firstValue("Location")).hasValue(url);

        Reply downloaded = get(url);
        assertThat(downloaded.status()).isEqualTo(200);
        assertThat(downloaded.raw().headers().firstValue("Content-Length")).hasValue(String.valueOf(PNG.length));
        assertThat(downloaded.raw().body()).endsWith("rest");
        assertThat(downloaded.raw().headers().firstValue("Content-Type")).hasValue("image/png");
        assertThat(downloaded.raw().headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");

        assertThat(send("DELETE", url, null).status()).isEqualTo(204);
        assertThat(get(url).status()).isEqualTo(404);
    }

    @Test
    void a_forbidden_type_is_422() throws Exception {
        Reply reply = upload("evil.svg", "image/svg+xml", "<svg onload=alert(1)>".getBytes(StandardCharsets.UTF_8));

        assertThat(reply.status()).isEqualTo(422);
        assertThat(reply.body().get("detail").asString()).contains("image/svg+xml");
    }

    @Test
    void a_file_lying_about_its_type_is_422() throws Exception {
        Reply reply = upload("fake.png", "image/png", "<html>not an image</html>".getBytes(StandardCharsets.UTF_8));

        assertThat(reply.status()).isEqualTo(422);
        assertThat(reply.body().get("detail").asString()).contains("does not match");
    }

    @Test
    void an_unknown_file_is_404() throws Exception {
        assertThat(get("/files/uploads/00000000-0000-0000-0000-000000000000.png").status()).isEqualTo(404);
        assertThat(get("/files/..%2F..%2Fpom.xml").status()).isIn(400, 404);
    }

    private Reply upload(String filename, String contentType, byte[] content) throws Exception {
        var body = new ByteArrayOutputStream();
        body.write(("--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return send(request("/files")
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())));
    }
}
