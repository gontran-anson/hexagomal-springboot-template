package com.dev.api.common;

import com.dev.api.common.controller.ApiExceptionHandler;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MapSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.providers.JavadocProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * La documentation de l'API : spec OpenAPI ({@code /v3/api-docs}) et page Scalar ({@code /docs}).
 *
 * Presque tout vient des contrôleurs et de leur <b>Javadoc</b> (docs/API-DOC.md). Ici :
 * <ul>
 *   <li>l'en-tête : titre, version du {@code pom.xml}, et l'introduction {@code resources/openapi/introduction.md} ;</li>
 *   <li>le schéma commun des erreurs ({@code ProblemDetail}) ;</li>
 *   <li>l'en-tête {@code Idempotency-Key} des {@code POST} et {@code PATCH} ({@link IdempotencyFilter}) ;</li>
 *   <li>le branchement de {@link OpenApiEnricher}, qui complète chaque opération (erreurs, exemples, en-têtes…).</li>
 * </ul>
 */
@Configuration
public class OpenApiConfiguration {

    @Bean
    OpenAPI openApi(@Value("${app.api-doc.title:${spring.application.name}}") String name, @Value("${app.version:dev}") String version)
            throws IOException {
        String introduction = new ClassPathResource("openapi/introduction.md").getContentAsString(StandardCharsets.UTF_8);
        Schema<?> problem = new ObjectSchema()
                .description("Erreur au format [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) (`application/problem+json`). "
                        + "Même forme pour toutes les erreurs de l'API.")
                .addProperty("type", new StringSchema().description("Type d'erreur (toujours `about:blank` ici)").example("about:blank"))
                .addProperty("title", new StringSchema().description("Intitulé du statut HTTP").example("Not Found"))
                .addProperty("status", new IntegerSchema().description("Statut HTTP, répété dans le corps").example(404))
                .addProperty("detail", new StringSchema().description("Explication lisible, à afficher ou journaliser")
                        .example("User 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10 not found"))
                .addProperty("instance", new StringSchema().description("Chemin de la requête en erreur")
                        .example("/users/3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10"))
                .addProperty("errors", new MapSchema().additionalProperties(new StringSchema())
                        .description("Erreurs de validation (400 seulement) : un message par champ invalide")
                        .example(Map.of("email", "must not be blank")));
        problem.setRequired(List.of("type", "title", "status"));
        return new OpenAPI()
                .info(new Info().title(name).version(version).description(introduction))
                .components(new Components().addSchemas("ProblemDetail", problem));
    }

    @Bean
    OpenApiEnricher openApiEnricher() {
        return new OpenApiEnricher(ApiExceptionHandler.class, OpenApiConfiguration.class.getPackageName());
    }

    @Bean
    OperationCustomizer javadocDrivenOperations(OpenApiEnricher enricher, ObjectProvider<JavadocProvider> javadocProvider) {
        return (operation, handler) -> {
            JavadocProvider javadoc = javadocProvider.getIfAvailable();
            return enricher.enrich(operation, handler, javadoc != null ? javadoc.getMethodJavadocThrows(handler.getMethod()) : Map.of());
        };
    }

    @Bean
    OperationCustomizer idempotencyKeyHeader() {
        return (operation, handler) -> {
            PostMapping post = handler.getMethodAnnotation(PostMapping.class);
            boolean multipart = post != null && List.of(post.consumes()).stream().anyMatch(c -> c.startsWith("multipart/"));
            if ((post != null && !multipart) || handler.hasMethodAnnotation(PatchMapping.class)) {
                operation.addParametersItem(new HeaderParameter().name(IdempotencyFilter.HEADER).required(false)
                        .description("Facultatif : une valeur unique par opération. Renvoyée avec la même requête dans les 24 h, "
                                + "la réponse de la première est rejouée sans nouvelle exécution.")
                        .schema(new StringSchema().maxLength(255).example("6f1d2b7e-0c6f-4e21-9a55-3f2a9c1e8b7d")));
            }
            return operation;
        };
    }

    @Bean
    OpenApiCustomizer javadocDrivenSpec(OpenApiEnricher enricher) {
        return enricher::enrich;
    }
}
