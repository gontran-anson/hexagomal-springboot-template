package com.dev.api.common.adapter.storage;

import com.dev.api.common.port.spi.HealthProbePort;
import software.amazon.awssdk.services.s3.S3Client;

/** Sonde {@code /health} : le bucket S3 est-il joignable avec nos identifiants ? (actif si {@code app.storage.driver: s3}) */
public final class S3HealthProbe implements HealthProbePort {

    private final S3Client s3;
    private final String bucket;

    public S3HealthProbe(S3Client s3, String bucket) {
        this.s3 = s3;
        this.bucket = bucket;
    }

    @Override
    public String name() {
        return "storage";
    }

    @Override
    public void check() {
        s3.headBucket(r -> r.bucket(bucket));
    }
}
