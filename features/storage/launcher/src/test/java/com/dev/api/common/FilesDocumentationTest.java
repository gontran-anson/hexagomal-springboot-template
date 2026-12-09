package com.dev.api.common;

import com.dev.api.FunctionalTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** La doc d'API de /files : paramètres et exemples, erreurs déclarées (throws), 201 + Location, 413 du multipart. */
class FilesDocumentationTest extends FunctionalTest {

    private JsonNode spec;

    @BeforeEach
    void loadSpec() throws Exception {
        spec = get("/v3/api-docs").body();
    }

    @Test
    void method_javadoc_feeds_title_description_parameters_and_responses() {
        JsonNode download = spec.at("/paths/~1files~1{key}/get");

        assertThat(download.get("summary").asString()).isEqualTo("Télécharger un fichier");
        assertThat(download.get("description").asString())
                .as("Markdown, without the title repeated").startsWith("Le type renvoyé").doesNotContain("<code>");
        assertThat(download.at("/parameters/0/description").asString()).isEqualTo("la clé rendue à l'envoi");
        assertThat(download.at("/parameters/0/example").asString()).isEqualTo("uploads/3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10.png");
        assertThat(download.at("/responses/200/content").propertyNames()).containsExactly("application/octet-stream");
        assertThat(download.at("/responses/200/headers/X-Content-Type-Options/description").asString()).contains("nosniff");
        assertThat(download.at("/tags/0").asString()).isEqualTo("File");
    }

    @Test
    void declared_exceptions_become_documented_errors_with_an_example() {
        JsonNode notFound = spec.at("/paths/~1files~1{key}/get/responses/404");

        assertThat(notFound.get("description").asString()).isEqualTo("aucun fichier sous cette clé");
        assertThat(notFound.at("/content/application~1problem+json/example/status").asInt()).isEqualTo(404);
        assertThat(notFound.at("/content/application~1problem+json/example/detail").asString()).isEqualTo("aucun fichier sous cette clé");
    }

    @Test
    void upload_and_download_list_only_their_own_errors() {
        JsonNode paths = spec.get("paths");

        assertThat(paths.at("/~1files/post/responses").propertyNames())
                .contains("201", "413", "422", "500").doesNotContain("404");
        assertThat(paths.at("/~1files/post/responses/201/headers").propertyNames()).contains("Location");
    }
}
