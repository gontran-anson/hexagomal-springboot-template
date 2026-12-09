package com.dev.api.common;

import com.dev.api.common.model.UploadPolicy;
import com.dev.api.common.port.api.FileServicePort;
import com.dev.api.common.port.spi.ObjectStoragePort;
import com.dev.api.common.service.FileService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Câblage de l'outil storage : le service d'upload derrière {@code /files}. */
@Configuration
public class FilesConfiguration {

    /** {@code POST /files} : images et PDF, 10 Mo max. Autre besoin → une autre {@link UploadPolicy}. */
    @Bean
    FileServicePort fileService(ObjectStoragePort storage) {
        return new FileService(storage, UploadPolicy.imagesAndPdf());
    }
}
