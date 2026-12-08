package com.dev.api.common.adapter.storage;

import com.dev.api.common.port.spi.ObjectStoragePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Le même contrat, contre un vrai serveur compatible S3 (RustFS ; MinIO ou AWS se configurent pareil).
 * Ignoré sans Docker.
 */
@Testcontainers(disabledWithoutDocker = true)
class S3ObjectStorageTest extends ObjectStorageContractTest {

    @Container
    static final GenericContainer<?> S3 = new GenericContainer<>("rustfs/rustfs:1.0.7")
            .withEnv("RUSTFS_ACCESS_KEY", "test-access")
            .withEnv("RUSTFS_SECRET_KEY", "test-secret")
            .withExposedPorts(9000)
            // Le port s'ouvre avant que le service soit prêt (503 au début) : attendre une vraie réponse.
            .waitingFor(Wait.forHttp("/").forPort(9000).forStatusCodeMatching(code -> code != 503));

    private S3ObjectStorage storage;

    @BeforeEach
    void setUp() {
        var props = new StorageConfiguration.S3Properties(
                "http://" + S3.getHost() + ":" + S3.getMappedPort(9000), "us-east-1",
                "test-" + UUID.randomUUID(), "test-access", "test-secret", true, true);
        var client = props.client();
        StorageConfiguration.S3.createBucketIfMissing(client, props.bucket());
        storage = new S3ObjectStorage(client, props.presigner(), props.bucket());
    }

    @Override
    protected ObjectStoragePort storage() {
        return storage;
    }

    @Test
    void temporary_url_downloads_without_credentials() throws Exception {
        storage.put("private/report.txt", "secret".getBytes(), "text/plain");

        URI url = storage.temporaryUrl("private/report.txt", Duration.ofMinutes(5)).orElseThrow();
        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(url).build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("secret");
    }
}
