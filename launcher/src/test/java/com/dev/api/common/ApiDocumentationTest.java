package com.dev.api.common;

import com.dev.api.FunctionalTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La doc d'API (/docs) est nourrie par la Javadoc des contrôleurs : chaque test vérifie un maillon de la chaîne
 * Javadoc → spec OpenAPI. S'il casse, la page Scalar s'appauvrit sans que rien d'autre ne le signale.
 * Paramètres, erreurs déclarées, 201 + Location, 413 : vérifiés sur /files par FilesDocumentationTest (outil storage).
 */
class ApiDocumentationTest extends FunctionalTest {

    private JsonNode spec;

    @BeforeEach
    void loadSpec() throws Exception {
        spec = get("/v3/api-docs").body();
    }

    @Test
    void introduction_comes_from_the_markdown_file() {
        assertThat(spec.at("/info/description").asString()).contains("## Démarrage rapide", "## Erreurs", "## Pagination");
        assertThat(spec.at("/info/version").asString()).isNotBlank().doesNotContain("@");
    }

    @Test
    void method_javadoc_feeds_title_and_markdown_description() {
        JsonNode health = spec.at("/paths/~1health/get");

        assertThat(health.get("summary").asString()).isEqualTo("Vérifier que le service peut servir");
        assertThat(health.get("description").asString())
                .as("Markdown, without the title repeated").startsWith("Interroge en parallèle").contains("**200**")
                .doesNotContain("<b>");
        assertThat(health.at("/responses/200/description").asString()).isEqualTo("toutes les dépendances répondent");
        assertThat(health.at("/tags/0").asString()).isEqualTo("Monitoring");
    }

    @Test
    void each_operation_lists_only_its_own_errors() {
        JsonNode paths = spec.get("paths");

        assertThat(paths.at("/~1ping/get/responses").propertyNames()).containsExactlyInAnyOrder("200", "500");
        assertThat(paths.has("/docs")).as("Scalar's own endpoints stay out of the spec").isFalse();
    }

    @Test
    void custom_javadoc_tags_add_responses_and_headers() {
        JsonNode health = spec.at("/paths/~1health/get/responses");

        assertThat(health.at("/503/description").asString()).contains("au moins une dépendance ne répond pas");
        assertThat(health.at("/503/content/application~1json/schema/$ref").asString()).endsWith("HealthResponse");
        assertThat(health.at("/200/headers/Cache-Control/description").asString()).contains("no-store");
    }

    @Test
    void record_javadoc_feeds_schema_fields_and_examples() {
        JsonNode uptime = spec.at("/components/schemas/UptimeResponse");

        assertThat(uptime.get("description").asString()).isEqualTo("Depuis quand le service tourne.");
        assertThat(uptime.at("/properties/uptime/description").asString()).isEqualTo("durée écoulée, en ISO-8601");
        assertThat(uptime.at("/properties/uptime/example").asString()).isEqualTo("PT1H30M15S");
        assertThat(uptime.at("/properties/uptimeSeconds/example").asLong()).as("typed example").isEqualTo(5415);
        assertThat(spec.at("/components/schemas/HealthResponse/properties/checks/example/database/status").asString())
                .as("JSON example").isEqualTo("UP");
    }

    @Test
    void sidebar_groups_controllers() {
        assertThat(spec.at("/x-tagGroups/0/name").asString()).isNotBlank();
        assertThat(spec.at("/x-tagGroups").findValuesAsString("name")).contains("Socle technique");
    }

    @Test
    void scalar_page_is_served() throws Exception {
        Reply page = get("/docs");

        assertThat(page.status()).isEqualTo(200);
        assertThat(page.raw().body()).contains("Scalar.createApiReference").contains("/v3/api-docs");
        assertThat(get("/docs/scalar.js").status()).as("bundled script, no CDN").isEqualTo(200);
    }
}
