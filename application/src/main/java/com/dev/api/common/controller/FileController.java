package com.dev.api.common.controller;

import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.model.StoredObject;
import com.dev.api.common.model.UploadedFile;
import com.dev.api.common.port.api.FileServicePort;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;

/**
 * Fichiers envoyés par les clients (images, PDF).
 *
 * Le serveur choisit seul la clé de stockage et vérifie que le contenu correspond au type annoncé. Le fichier est
 * stocké sur disque ou dans un bucket S3 selon la configuration, sans différence pour le client.
 *
 * ⚠️ Pas d'authentification dans le template : protéger ces routes avant toute mise en ligne.
 */
@RestController
@RequestMapping("/files")
public class FileController {

    /**
     * Un fichier stocké.
     *
     * @param key la clé du fichier, à conserver pour le relire ou le supprimer.
     *            Ex. {@code uploads/3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10.png}
     * @param url le chemin de téléchargement. Ex. {@code /files/uploads/3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10.png}
     */
    public record StoredFileResponse(String key, String url) {}

    private static final String FOLDER = "uploads";

    private final FileServicePort files;

    public FileController(FileServicePort files) {
        this.files = files;
    }

    /**
     * Envoyer un fichier.
     *
     * Corps {@code multipart/form-data}, champ {@code file}. Acceptés : PNG, JPEG, WebP, PDF, 10 Mo maximum
     * (au-delà : 413). Le nom d'origine est ignoré ; l'URL du fichier est dans l'en-tête {@code Location}.
     *
     * @param file le fichier (PNG, JPEG, WebP ou PDF ; 10 Mo maximum)
     * @return la clé et l'URL du fichier stocké
     * @throws BusinessRuleException fichier vide, trop gros, de type non accepté, ou dont le contenu ne correspond pas au type annoncé
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<StoredFileResponse> uploadFile(@RequestParam("file") MultipartFile file)
            throws BusinessRuleException, IOException {
        try (InputStream content = file.getInputStream()) {
            String key = files.upload(new UploadedFile(file.getOriginalFilename(), file.getContentType(), file.getSize(), content), FOLDER);
            URI location = URI.create("/files/" + key);
            return ResponseEntity.created(location).body(new StoredFileResponse(key, location.toString()));
        }
    }

    /**
     * Télécharger un fichier.
     *
     * Le type renvoyé est celui retenu par le serveur à l'envoi, jamais celui annoncé par le client.
     *
     * @param key la clé rendue à l'envoi. Ex. {@code uploads/3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10.png}
     * @return le contenu du fichier ; {@code Content-Type} = le type vérifié à l'envoi ({@code image/png}…)
     * @throws NotFoundException aucun fichier sous cette clé
     * @header X-Content-Type-Options {@code nosniff} : le navigateur doit respecter le type annoncé
     */
    @GetMapping("/{*key}")
    public ResponseEntity<InputStreamResource> downloadFile(@PathVariable String key) throws NotFoundException {
        StoredObject file = files.download(key.substring(1));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.info().contentType()))
                .contentLength(file.info().size())
                // Le navigateur doit croire le Content-Type, pas « deviner » du HTML dans une image.
                .header("X-Content-Type-Options", "nosniff")
                .body(new InputStreamResource(file.content()));
    }

    /**
     * Supprimer un fichier.
     *
     * Réussit aussi si le fichier n'existait pas (opération idempotente).
     *
     * @param key la clé rendue à l'envoi. Ex. {@code uploads/3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10.png}
     * @return le fichier est supprimé (ou n'existait pas)
     */
    @DeleteMapping("/{*key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFile(@PathVariable String key) {
        files.delete(key.substring(1));
    }
}
