package com.dev.api.common.adapter.storage;

import com.dev.api.common.port.spi.ObjectStoragePort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;
import java.nio.file.Path;

/**
 * Choix de l'adaptateur {@link ObjectStoragePort} : {@code app.storage.driver} = {@code local} (défaut) | {@code s3}.
 */
@Configuration
@EnableConfigurationProperties(StorageConfiguration.S3Properties.class)
public class StorageConfiguration {

    /**
     * {@code app.storage.s3.*}.
     *
     * @param endpoint     vide pour AWS ; {@code http://localhost:9000} pour MinIO/RustFS
     * @param accessKey    vide → chaîne d'identifiants AWS par défaut (variables d'environnement, rôle IAM…)
     * @param pathStyle    {@code true} pour MinIO/RustFS ({@code http://host/bucket/key}), {@code false} pour AWS
     * @param createBucket crée le bucket au démarrage s'il manque (pratique en dev, à éviter en prod)
     */
    @ConfigurationProperties("app.storage.s3")
    public record S3Properties(String endpoint, String region, String bucket, String accessKey, String secretKey,
                               boolean pathStyle, boolean createBucket) {

        public S3Client client() {
            var builder = S3Client.builder()
                    .region(Region.of(region))
                    .credentialsProvider(credentials())
                    .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(pathStyle).build())
                    // Les sommes de contrôle « par défaut » récentes du SDK ne sont pas comprises de tous les
                    // services compatibles S3 : on ne les envoie que lorsque l'opération l'exige.
                    .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                    .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);
            if (endpoint != null && !endpoint.isBlank()) builder.endpointOverride(URI.create(endpoint));
            return builder.build();
        }

        public S3Presigner presigner() {
            var builder = S3Presigner.builder()
                    .region(Region.of(region))
                    .credentialsProvider(credentials())
                    .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(pathStyle).build());
            if (endpoint != null && !endpoint.isBlank()) builder.endpointOverride(URI.create(endpoint));
            return builder.build();
        }

        private AwsCredentialsProvider credentials() {
            return accessKey == null || accessKey.isBlank()
                    ? DefaultCredentialsProvider.builder().build()
                    : StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey));
        }
    }

    @Bean
    @ConditionalOnProperty(name = "app.storage.driver", havingValue = "local", matchIfMissing = true)
    ObjectStoragePort localObjectStorage(@Value("${app.storage.local.root:./storage}") Path root) {
        return new LocalObjectStorage(root);
    }

    @Configuration
    @ConditionalOnProperty(name = "app.storage.driver", havingValue = "s3")
    static class S3 {

        @Bean(destroyMethod = "close")
        S3Client s3Client(S3Properties properties) {
            S3Client client = properties.client();
            if (properties.createBucket()) createBucketIfMissing(client, properties.bucket());
            return client;
        }

        @Bean(destroyMethod = "close")
        S3Presigner s3Presigner(S3Properties properties) {
            return properties.presigner();
        }

        @Bean
        ObjectStoragePort s3ObjectStorage(S3Client client, S3Presigner presigner, S3Properties properties) {
            return new S3ObjectStorage(client, presigner, properties.bucket());
        }

        @Bean
        S3HealthProbe s3HealthProbe(S3Client client, S3Properties properties) {
            return new S3HealthProbe(client, properties.bucket());
        }

        static void createBucketIfMissing(S3Client client, String bucket) {
            try {
                client.headBucket(r -> r.bucket(bucket));
            } catch (NoSuchBucketException e) {
                client.createBucket(r -> r.bucket(bucket));
            } catch (S3Exception e) {
                if (e.statusCode() != 404) throw e;
                client.createBucket(r -> r.bucket(bucket));
            }
        }
    }
}
