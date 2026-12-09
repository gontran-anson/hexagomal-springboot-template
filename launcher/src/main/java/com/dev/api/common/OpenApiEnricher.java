package com.dev.api.common;

import com.github.therapi.runtimejavadoc.CommentFormatter;
import com.github.therapi.runtimejavadoc.MethodJavadoc;
import com.github.therapi.runtimejavadoc.OtherJavadoc;
import com.github.therapi.runtimejavadoc.RuntimeJavadoc;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.BinarySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.ResolvableType;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.method.HandlerMethod;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enrichit la spec que springdoc déduit des contrôleurs, à partir de leur signature et de leur Javadoc.
 * Toutes les conventions sont décrites dans docs/API-DOC.md ; en bref :
 *
 * <ul>
 *   <li>{@code throws X} + {@code @throws X texte} → réponse d'erreur (statut de {@code ApiExceptionHandler}) avec exemple ;</li>
 *   <li>{@code @response 503 texte} → réponse supplémentaire, même corps que le succès ;</li>
 *   <li>{@code @header Nom texte} → en-tête des réponses de succès ;</li>
 *   <li>{@code ex. {@code valeur}} dans une description de champ ou de paramètre → exemple ;</li>
 *   <li>automatiquement : {@code 400} si {@code @Valid}, {@code 413} si multipart, {@code 500} partout,
 *       {@code Location} sur un {@code 201}, corps binaire pour un {@code Resource} ;</li>
 *   <li>textes Javadoc (HTML) convertis en Markdown, groupes de la barre latérale ({@code x-tagGroups}).</li>
 * </ul>
 */
final class OpenApiEnricher {

    static final String PROBLEM_JSON = "application/problem+json";
    private static final String PROBLEM_REF = "#/components/schemas/ProblemDetail";
    private static final String CORE_GROUP = "Socle technique";
    private static final String BUSINESS_GROUP = "Métier";
    private static final Pattern EXAMPLE = Pattern.compile("(?:\\b[Ee]x\\.|[Ee]xemple\\s*:)\\s*`([^`]+)`");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final CommentFormatter FORMATTER = new CommentFormatter();

    private final Map<Class<?>, HttpStatus> statuses;
    private final String corePackage;
    /** Tag springdoc d'origine ({@code file-controller}) → groupe de la barre latérale. */
    private final Map<String, String> groupOfTag = new ConcurrentHashMap<>();

    OpenApiEnricher(Class<?> exceptionAdvice, String corePackage) {
        this.statuses = statusesHandledBy(exceptionAdvice);
        this.corePackage = corePackage;
    }

    // ------------------------------------------------------------------------------------------------
    // Par opération : ce que seule la méthode Java permet de savoir.

    Operation enrich(Operation operation, HandlerMethod handler, Map<String, String> throwsJavadoc) {
        Method method = handler.getMethod();
        if (operation.getResponses() == null) operation.setResponses(new ApiResponses());
        String group = handler.getBeanType().getPackageName().startsWith(corePackage) ? CORE_GROUP : BUSINESS_GROUP;
        if (operation.getTags() != null) operation.getTags().forEach(tag -> groupOfTag.put(tag, group));

        if (Resource.class.isAssignableFrom(bodyType(method)) || bodyType(method) == byte[].class) {
            successes(operation).forEach(r -> r.setContent(new Content()
                    .addMediaType("application/octet-stream", new MediaType().schema(new BinarySchema()))));
        }
        ApiResponse created = operation.getResponses().get("201");
        if (created != null) {
            created.addHeaderObject("Location", new Header().description("URL de la ressource créée")
                    .schema(new StringSchema().format("uri-reference")));
        }

        MethodJavadoc javadoc = RuntimeJavadoc.getJavadoc(method);
        for (OtherJavadoc tag : javadoc.getOther()) {
            String[] parts = FORMATTER.format(tag.getComment()).trim().split("\\s+", 2);
            String text = parts.length > 1 ? parts[1] : "";
            if (tag.getName().equals("response") && parts[0].matches("\\d{3}")) {
                Content sameBody = successes(operation).stream().map(ApiResponse::getContent)
                        .filter(Objects::nonNull).findFirst().orElse(null);
                operation.getResponses().addApiResponse(parts[0], new ApiResponse().description(text).content(sameBody));
            } else if (tag.getName().equals("header")) {
                successes(operation).forEach(r -> r.addHeaderObject(parts[0],
                        new Header().description(text).schema(new StringSchema())));
            }
        }

        for (Class<?> type : method.getExceptionTypes()) {
            HttpStatus status = statusOf(type);
            if (status == null) continue;
            String text = throwsJavadoc.getOrDefault(type.getName(), throwsJavadoc.get(type.getSimpleName()));
            addProblem(operation, status, text != null ? text : status.getReasonPhrase());
        }
        if (Arrays.stream(handler.getMethodParameters()).anyMatch(p -> p.hasParameterAnnotation(Valid.class))) {
            addProblem(operation, HttpStatus.BAD_REQUEST, "Requête invalide : un message par champ invalide dans `errors`.");
        }
        if (operation.getRequestBody() != null && operation.getRequestBody().getContent() != null
                && operation.getRequestBody().getContent().containsKey("multipart/form-data")) {
            addProblem(operation, HttpStatus.CONTENT_TOO_LARGE, "Fichier trop gros (10 Mo maximum).");
        }
        addProblem(operation, HttpStatus.INTERNAL_SERVER_ERROR,
                "Erreur inattendue. Le détail n'est pas exposé : il est dans les journaux du serveur.");
        return operation;
    }

    // ------------------------------------------------------------------------------------------------
    // Sur la spec complète : textes, exemples, groupes.

    void enrich(OpenAPI openApi) {
        if (openApi.getTags() != null) openApi.getTags().forEach(t -> t.setDescription(markdown(t.getDescription())));
        if (openApi.getPaths() != null) {
            openApi.getPaths().forEach((path, item) -> item.readOperations().forEach(op -> enrich(openApi, path, op)));
        }
        if (openApi.getComponents() != null && openApi.getComponents().getSchemas() != null) {
            openApi.getComponents().getSchemas().values().forEach(OpenApiEnricher::enrichSchema);
        }
        renameTagsAndGroup(openApi);
        sortPaths(openApi);
    }

    /** Collection avant élément ({@code /users} puis {@code /users/{id}}) : Lister, Créer, Lire, Remplacer, Supprimer. */
    private static void sortPaths(OpenAPI openApi) {
        if (openApi.getPaths() == null) return;
        Paths sorted = new Paths();
        openApi.getPaths().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> sorted.addPathItem(e.getKey(), e.getValue()));
        openApi.setPaths(sorted);
    }

    private void enrich(OpenAPI openApi, String path, Operation op) {
        String summary = markdown(op.getSummary());
        String description = markdown(op.getDescription());
        if (description != null && summary != null && description.startsWith(summary)) {
            description = description.substring(summary.length()).trim();             // le titre n'est pas répété
        }
        op.setSummary(summary != null && summary.endsWith(".") ? summary.substring(0, summary.length() - 1) : summary);
        op.setDescription(description == null || description.isEmpty() ? null : description);
        if (op.getParameters() != null) {
            for (Parameter p : op.getParameters()) {
                p.setDescription(markdown(p.getDescription()));
                Object example = exampleIn(p.getDescription(), typeOf(p.getSchema()));
                if (example != null && p.getExample() == null) p.setExample(example);
                p.setDescription(withoutExample(p.getDescription()));
            }
        }
        if (op.getRequestBody() != null) op.getRequestBody().setDescription(markdown(op.getRequestBody().getDescription()));
        if (op.getResponses() == null) return;
        ApiResponses sorted = new ApiResponses();                                    // 2xx, puis 4xx, puis 5xx
        op.getResponses().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> sorted.addApiResponse(e.getKey(), e.getValue()));
        op.setResponses(sorted);
        op.getResponses().forEach((code, response) -> {
            response.setDescription(markdown(response.getDescription()));
            if (response.getHeaders() != null) response.getHeaders().values().forEach(h -> h.setDescription(markdown(h.getDescription())));
            MediaType problem = response.getContent() != null ? response.getContent().get(PROBLEM_JSON) : null;
            if (problem != null && problem.getExample() == null) {
                problem.setExample(problemExample(openApi, path, op, Integer.parseInt(code), response.getDescription()));
            }
        });
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void enrichSchema(Schema<?> schema) {
        schema.setDescription(markdown(schema.getDescription()));
        if (schema.getProperties() == null) return;
        for (Schema property : schema.getProperties().values()) {
            property.setDescription(markdown(property.getDescription()));
            Object example = exampleIn(property.getDescription(), typeOf(property));
            if (example != null && property.getExample() == null) property.setExample(example);
            property.setDescription(withoutExample(property.getDescription()));
        }
    }

    /** {@code monitoring-controller} → « Monitoring », et groupes {@code x-tagGroups} (Métier, Socle technique). */
    private void renameTagsAndGroup(OpenAPI openApi) {
        Map<String, String> names = new HashMap<>();
        groupOfTag.keySet().forEach(tag -> names.put(tag, readable(tag)));
        if (openApi.getPaths() != null) {
            openApi.getPaths().values().forEach(item -> item.readOperations().forEach(op -> {
                if (op.getTags() != null) op.setTags(op.getTags().stream().map(t -> names.getOrDefault(t, readable(t))).toList());
            }));
        }
        Map<String, Tag> tags = new LinkedHashMap<>();
        if (openApi.getTags() != null) openApi.getTags().forEach(t -> tags.put(names.getOrDefault(t.getName(), readable(t.getName())), t));
        Map<String, List<String>> groups = new LinkedHashMap<>();   // Métier d'abord, puis le socle
        groups.put(BUSINESS_GROUP, new ArrayList<>());
        groups.put(CORE_GROUP, new ArrayList<>());
        groupOfTag.forEach((tag, group) -> {
            String name = names.get(tag);
            tags.computeIfAbsent(name, n -> new Tag()).setName(name);
            if (!groups.get(group).contains(name)) groups.get(group).add(name);
        });
        groups.values().forEach(list -> list.sort(String::compareTo));
        openApi.setTags(tags.values().stream().sorted((a, b) -> a.getName().compareTo(b.getName())).toList());
        List<Map<String, Object>> tagGroups = new ArrayList<>();
        groups.forEach((group, list) -> {
            if (!list.isEmpty()) tagGroups.add(Map.of("name", group, "tags", list));
        });
        openApi.addExtension("x-tagGroups", tagGroups);
    }

    // ------------------------------------------------------------------------------------------------

    private static Map<String, Object> problemExample(OpenAPI openApi, String path, Operation op, int status, String description) {
        Map<String, Object> example = new LinkedHashMap<>();
        HttpStatus httpStatus = HttpStatus.resolve(status);
        example.put("type", "about:blank");
        example.put("title", httpStatus != null ? httpStatus.getReasonPhrase() : "Error");
        example.put("status", status);
        example.put("detail", status == 400 ? "Validation failed" : status == 500 ? "Unexpected error" : description);
        example.put("instance", path.replace("{id}", "3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10").replace("{key}", "uploads/3f2a9c1e.png"));
        if (status == 400) {
            Map<String, String> errors = new LinkedHashMap<>();
            Schema<?> body = requestSchema(openApi, op);
            if (body != null && body.getRequired() != null && body.getProperties() != null) {
                for (String field : body.getRequired()) {
                    Schema<?> property = body.getProperties().get(field);
                    boolean text = "string".equals(typeOf(property)) && property.getFormat() == null;
                    errors.put(field, text ? "must not be blank" : "must not be null");
                    if (errors.size() == 2) break;
                }
            }
            if (!errors.isEmpty()) example.put("errors", errors);
        }
        return example;
    }

    private static Schema<?> requestSchema(OpenAPI openApi, Operation op) {
        if (op.getRequestBody() == null || op.getRequestBody().getContent() == null) return null;
        MediaType json = op.getRequestBody().getContent().get("application/json");
        if (json == null || json.getSchema() == null) return null;
        String ref = json.getSchema().get$ref();
        if (ref == null) return json.getSchema();
        return openApi.getComponents().getSchemas().get(ref.substring(ref.lastIndexOf('/') + 1));
    }

    static void addProblem(Operation operation, HttpStatus status, String description) {
        if (operation.getResponses() == null) operation.setResponses(new ApiResponses());
        String code = String.valueOf(status.value());
        ApiResponse existing = operation.getResponses().get(code);
        if (existing != null && existing.getContent() != null && existing.getContent().containsKey(PROBLEM_JSON)) {
            existing.setDescription(existing.getDescription() + " ; " + description);   // deux causes, même statut
            return;
        }
        operation.getResponses().addApiResponse(code, new ApiResponse().description(description).content(new Content()
                .addMediaType(PROBLEM_JSON, new MediaType().schema(new Schema<>().$ref(PROBLEM_REF)))));
    }

    private static List<ApiResponse> successes(Operation operation) {
        List<ApiResponse> list = new ArrayList<>();
        operation.getResponses().forEach((code, r) -> {
            if (code.startsWith("2")) list.add(r);
        });
        return list;
    }

    /** Type du corps de la réponse, {@code ResponseEntity<X>} déballé. */
    private static Class<?> bodyType(Method method) {
        ResolvableType type = ResolvableType.forMethodReturnType(method);
        if (ResponseEntity.class.isAssignableFrom(type.toClass())) type = type.getGeneric(0);
        return type.toClass();
    }

    /** Le type d'un schéma, en OpenAPI 3.0 ({@code type}) comme 3.1 ({@code types}). */
    private static String typeOf(Schema<?> schema) {
        if (schema == null) return null;
        if (schema.getType() != null) return schema.getType();
        return schema.getTypes() != null && !schema.getTypes().isEmpty() ? schema.getTypes().iterator().next() : null;
    }

    /** {@code ex. `42`} dans une description → l'exemple, typé selon le schéma (texte brut pour une chaîne). */
    static Object exampleIn(String description, String type) {
        if (description == null) return null;
        Matcher m = EXAMPLE.matcher(description);
        if (!m.find()) return null;
        String raw = m.group(1).trim();
        if (!"string".equals(type)) {
            try {
                return JSON.readValue(raw, Object.class);
            } catch (RuntimeException notJson) {
                // texte brut
            }
        }
        return raw.length() > 1 && raw.startsWith("\"") && raw.endsWith("\"") ? raw.substring(1, raw.length() - 1) : raw;
    }

    /** La description sans son « Ex. `…` » : l'exemple est affiché à part par Scalar. */
    static String withoutExample(String description) {
        if (description == null) return null;
        String text = EXAMPLE.matcher(description).replaceFirst("").replaceAll("[\\s.;,]+$", "").trim();
        return text.isEmpty() ? null : text;
    }

    /** Le HTML produit par la Javadoc ({@code <code>}, {@code <b>}, entités…) en Markdown, que Scalar affiche proprement. */
    static String markdown(String html) {
        if (html == null) return null;
        String text = html
                .replaceAll("(?s)<code>(.*?)</code>", "`$1`")
                .replaceAll("(?s)<(b|strong)>(.*?)</\\1>", "**$2**")
                .replaceAll("(?s)<(i|em)>(.*?)</\\1>", "*$2*")
                .replaceAll("(?s)<li>\\s*", "\n- ").replaceAll("(?s)</?(ul|ol|li|p)>", "\n")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
                .replaceAll("\n[ \t]+", "\n").replaceAll("\n{3,}", "\n\n");
        return text.trim();
    }

    private static String readable(String tag) {
        if (!tag.endsWith("-controller")) return tag;
        String words = tag.substring(0, tag.length() - "-controller".length()).replace('-', ' ');
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    /** Exception → statut, lus sur les {@code @ExceptionHandler} + {@code @ResponseStatus} de l'advice. */
    private static Map<Class<?>, HttpStatus> statusesHandledBy(Class<?> advice) {
        Map<Class<?>, HttpStatus> statuses = new HashMap<>();
        for (Method m : advice.getDeclaredMethods()) {
            ExceptionHandler handler = AnnotatedElementUtils.findMergedAnnotation(m, ExceptionHandler.class);
            ResponseStatus status = AnnotatedElementUtils.findMergedAnnotation(m, ResponseStatus.class);
            if (handler != null && status != null) {
                for (Class<?> type : handler.value()) statuses.put(type, status.code());
            }
        }
        return statuses;
    }

    /** Statut de l'exception ou de sa plus proche parente — sauf le filet {@code Exception} → 500 (ajouté partout). */
    private HttpStatus statusOf(Class<?> type) {
        for (Class<?> c = type; c != null && c != Exception.class; c = c.getSuperclass()) {
            if (statuses.containsKey(c)) return statuses.get(c);
        }
        return null;
    }
}
