import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Générateur de module CRUD complet, de bout en bout : modèle, port API + service, port SPI + adaptateur JPA,
 * migration SQL, contrôleur REST, configuration, tests unitaires et fonctionnel.
 *
 * Usage, depuis la racine du projet (aucune installation : le JDK exécute ce fichier directement) :
 *
 *   java scripts/GenerateModule.java User firstName:String email:String age:Integer
 *   java scripts/GenerateModule.java Post title:String author:User          (author:User = référence vers User)
 *   java scripts/GenerateModule.java Person name:String --plural=People
 *   java scripts/GenerateModule.java Post title:String --access=public     (outil auth : roles | authenticated | public)
 *   java scripts/GenerateModule.java --remove Post [--yes]
 *
 * Types : String Integer Long Double Boolean BigDecimal LocalDate Instant UUID, ou le nom d'un modèle déjà généré.
 * N'écrase jamais rien : si un seul fichier existe déjà, aucun n'est écrit.
 * Documentation : docs/GENERATEUR.md
 */
public class GenerateModule {

    record Type(String importName, String constraint, String javaSample, String jsonSample, String sql) {}

    static final Map<String, Type> TYPES = new LinkedHashMap<>();
    static {
        TYPES.put("String", new Type(null, "NotBlank", "\"example\"", "\"example\"", "VARCHAR(255)"));
        TYPES.put("Integer", new Type(null, "NotNull", "42", "42", "${integer}"));
        TYPES.put("Long", new Type(null, "NotNull", "42L", "42", "${bigint}"));
        TYPES.put("Double", new Type(null, "NotNull", "4.2", "4.2", "${double}"));
        TYPES.put("Boolean", new Type(null, "NotNull", "true", "true", "${boolean}"));
        TYPES.put("BigDecimal", new Type("java.math.BigDecimal", "NotNull", "new BigDecimal(\"9.99\")", "9.99", "NUMERIC(38, 2)"));
        TYPES.put("LocalDate", new Type("java.time.LocalDate", "NotNull", "LocalDate.parse(\"2026-01-31\")", "\"2026-01-31\"", "DATE"));
        TYPES.put("Instant", new Type("java.time.Instant", "NotNull", "Instant.parse(\"2026-01-31T10:00:00Z\")", "\"2026-01-31T10:00:00Z\"", "${instant}"));
        TYPES.put("UUID", new Type("java.util.UUID", "NotNull", "UUID.fromString(\"00000000-0000-0000-0000-000000000001\")", "\"00000000-0000-0000-0000-000000000001\"", "${uuid}"));
    }

    /** Une référence vers un autre modèle : un UUID côté Java, une clé étrangère côté SQL. */
    static final Type REFERENCE = new Type("java.util.UUID", "NotNull", "KNOWN_REFERENCE", "\"%s\"", "${uuid}");

    static final Set<String> RESERVED = Set.of("id", "abstract", "assert", "boolean", "break", "byte", "case", "catch",
            "char", "class", "const", "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally",
            "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native", "new",
            "package", "private", "protected", "public", "return", "short", "static", "strictfp", "super", "switch",
            "synchronized", "this", "throw", "throws", "transient", "try", "void", "volatile", "while", "record", "var",
            "yield", "true", "false", "null", "command", "model", "entity", "request", "page", "size", "createdAt", "updatedAt");

    /** @param ref le modèle référencé ({@code User}), ou {@code null} pour un champ simple */
    record Field(String name, String type, String ref, String refTable) {
        Type t() {
            return ref != null ? REFERENCE : TYPES.get(type);
        }

        String column() {
            return separated(name, "_");
        }
    }

    static final String USAGE = """
            Usage : java scripts/GenerateModule.java <Modèle> <champ:Type>... [--plural=<Pluriel>] [--access=roles|authenticated|public]
                    java scripts/GenerateModule.java --remove <Modèle> [--yes]
              ex.   java scripts/GenerateModule.java User firstName:String email:String age:Integer
                    java scripts/GenerateModule.java Post title:String author:User
            Types : %s, ou le nom d'un modèle déjà généré (référence)""".formatted(String.join(" ", TYPES.keySet()));

    public static void main(String[] args) throws IOException {
        List<String> positional = new ArrayList<>();
        String plural = null, access = null;
        boolean remove = false, yes = false;
        for (String arg : args) {
            if (arg.startsWith("--plural=")) plural = arg.substring("--plural=".length());
            else if (arg.startsWith("--access=")) access = arg.substring("--access=".length());
            else if (arg.equals("--remove")) remove = true;
            else if (arg.equals("--yes")) yes = true;
            else if (arg.startsWith("--")) fail("Option inconnue « " + arg + " ».\n" + USAGE);
            else positional.add(arg);
        }

        Path root = Path.of("").toAbsolutePath();
        if (!Files.exists(root.resolve("domain/pom.xml")) || !Files.isDirectory(root.resolve("launcher"))) {
            fail("À lancer depuis la racine du projet (là où se trouvent domain/ et launcher/).");
        }
        String base = basePackage(root);

        if (positional.isEmpty()) fail(USAGE);
        String model = positional.get(0);
        if (!model.matches("[A-Z][A-Za-z0-9]*")) fail("Modèle invalide « " + model + " » : PascalCase attendu (ex. User, BlogPost).");
        if (model.equalsIgnoreCase("common")) fail("« common » est réservé au module de base.");

        if (remove) {
            if (positional.size() != 1) fail(USAGE);
            remove(root, base, model, yes);
            return;
        }

        if (positional.size() < 2) fail(USAGE);
        if (plural != null && !plural.matches("[A-Z][A-Za-z0-9]*")) fail("Pluriel invalide « " + plural + " » : PascalCase attendu.");

        List<Field> fields = new ArrayList<>();
        for (String spec : positional.subList(1, positional.size())) {
            String[] parts = spec.split(":");
            if (parts.length != 2) fail("Champ invalide « " + spec + " » : forme attendue nom:Type.\n" + USAGE);
            String name = parts[0], type = parts[1];
            if (!name.matches("[a-z][A-Za-z0-9]*")) fail("Nom de champ invalide « " + name + " » : camelCase attendu.");

            Field field;
            if (TYPES.containsKey(type)) {
                field = new Field(name, type, null, null);
            } else if (type.matches("[A-Z][A-Za-z0-9]*")) {
                if (type.equals(model)) fail("Auto-référence (« " + spec + " ») non prise en charge : voir docs/GENERATEUR.md.");
                Path refEntity = src(root, base, type.toLowerCase(), "infrastructure", "main", "adapter/" + type + "Entity");
                if (!Files.exists(refEntity)) {
                    fail("Référence « " + spec + " » : le modèle " + type + " n'existe pas (générez-le d'abord).\n" + USAGE);
                }
                // author:User → champ authorId ; authorId:User aussi.
                String refName = (name.endsWith("Id") ? name.substring(0, name.length() - 2) : name) + "Id";
                field = new Field(refName, "UUID", type, tableOf(refEntity));
            } else {
                fail("Type inconnu « " + type + " ».\n" + USAGE);
                return;
            }
            if (RESERVED.contains(field.name())) fail("Nom de champ réservé : « " + field.name() + " ».");
            if (fields.stream().anyMatch(f -> f.name().equals(field.name()))) fail("Champ en double : « " + field.name() + " ».");
            fields.add(field);
        }

        new GenerateModule(root, base, model, plural != null ? plural : plural(model), fields, access(root, model, access)).run();
    }

    /**
     * Outil auth installé : qui peut appeler le module. {@code roles} (défaut) : un rôle par action
     * ({@code post:read|create|update|delete}), donnés au profil admin ; {@code authenticated} : tout compte connecté ;
     * {@code public} : sans jeton. Sans l'outil auth : {@code null}.
     */
    static String access(Path root, String model, String option) throws IOException {
        boolean auth = Files.readString(root.resolve("application/pom.xml")).contains("hexa:begin auth");
        if (!auth) {
            if (option != null) fail("--access demande l'outil d'authentification (./hexa feature:add auth-local | auth-keycloak).");
            return null;
        }
        if (option == null && System.console() != null) {
            String answer = System.console().readLine("""
                    Accès au module %s :
                      1) par rôle (%s:read, :create, :update, :delete ; donnés au profil admin)  [défaut]
                      2) tout compte connecté
                      3) public (sans jeton)
                    Choix [1] : """.formatted(model, separated(model, "-")));
            option = switch (answer == null ? "" : answer.trim()) {
                case "2" -> "authenticated";
                case "3" -> "public";
                default -> "roles";
            };
        }
        if (option == null) option = "roles";
        if (!List.of("roles", "authenticated", "public").contains(option)) {
            fail("--access=" + option + " : roles, authenticated ou public.");
        }
        return option;
    }

    // ------------------------------------------------------------------------------------------------

    private final Path root;
    private final String basePackage;
    private final String model;
    private final List<Field> fields;
    private final List<Field> refFields;
    private final List<String> refModels;
    private final Map<String, String> vars = new HashMap<>();
    /** {@code roles} | {@code authenticated} | {@code public}, ou {@code null} sans l'outil auth. */
    private final String access;

    GenerateModule(Path root, String basePackage, String model, String plural, List<Field> fields, String access) {
        this.access = access;
        this.root = root;
        this.basePackage = basePackage;
        this.model = model;
        this.fields = fields;
        this.refFields = fields.stream().filter(f -> f.ref() != null).toList();
        this.refModels = refFields.stream().map(Field::ref).distinct().toList();

        vars.put("BASE", basePackage);
        vars.put("M", model);
        vars.put("Ms", plural);
        vars.put("ms", decapitalize(plural));
        vars.put("pkg", model.toLowerCase());
        vars.put("path", separated(plural, "-"));
        vars.put("table", separated(plural, "_"));
        vars.put("params", join(fields, f -> f.type() + " " + f.name(), ", "));
        // En-tête des records de premier niveau : un champ par ligne au-delà de 3 champs.
        String wrap = fields.size() > 3 ? ",\n        " : ", ";
        String open = fields.size() > 3 ? "\n        " : "";
        vars.put("recordParams", open + join(fields, f -> f.type() + " " + f.name(), wrap));
        vars.put("validatedParams", open + join(fields, f -> "@" + f.t().constraint() + " " + f.type() + " " + f.name(), wrap));
        vars.put("args", join(fields, Field::name, ", "));
        vars.put("commandArgs", join(fields, f -> "command." + f.name() + "()", ", "));
        vars.put("modelArgs", join(fields, f -> "model." + f.name() + "()", ", "));
        vars.put("requireNonNull", join(fields, f -> "        Objects.requireNonNull(" + f.name() + ", \"" + f.name() + "\");", "\n"));
        vars.put("entityFields", join(fields, f -> "    @Column(name = \"" + f.column() + "\", nullable = false)\n    private " + f.type() + " " + f.name() + ";", "\n\n"));
        vars.put("entityAssign", join(fields, f -> "        this." + f.name() + " = " + f.name() + ";", "\n"));
        vars.put("javaSamples", join(fields, f -> f.t().javaSample(), ", "));
        vars.put("jsonBody", "{" + join(fields, f -> "\"" + f.name() + "\": " + f.t().jsonSample(), ", ") + "}");
        vars.put("fieldNames", join(fields, f -> "\"" + f.name() + "\"", ", "));
        vars.put("firstField", fields.get(0).name());

        // --- Références vers d'autres modèles -------------------------------------------------------
        vars.put("m", decapitalize(model));
        vars.put("refCtorParams", join(refModels, r -> ", " + r + "PersistencePort " + persistence(r), ""));
        vars.put("refCtorFields", join(refModels, r -> "    private final " + r + "PersistencePort " + persistence(r) + ";\n", ""));
        vars.put("refCtorAssign", join(refModels, r -> "\n        this." + persistence(r) + " = " + persistence(r) + ";", ""));
        vars.put("refArgs", join(refModels, r -> ", " + persistence(r), ""));
        vars.put("refFakeArgs", join(refModels, r -> ", new InMemory" + r + "Persistence()", ""));
        vars.put("refChecks", join(refFields, f -> "        if (!" + persistence(f.ref()) + ".existsById(command." + f.name() + "())) {\n"
                + "            throw new BusinessRuleException(\"" + f.ref() + " \" + command." + f.name() + "() + \" does not exist\");\n"
                + "        }\n", ""));
        // --- Accès (outil auth) ----------------------------------------------------------------------
        String role = separated(model, "-");
        for (String action : List.of("read", "create", "update", "delete")) {
            String key = "pre" + Character.toUpperCase(action.charAt(0)) + action.substring(1);
            vars.put(key, "roles".equals(access) ? "@PreAuthorize(\"hasAuthority('" + role + ":" + action + "')\")\n    " : "");
        }
        vars.put("role", role);
        vars.put("bodyArgs", refFields.isEmpty() ? "" : ".formatted(" + join(refFields, f -> f.ref() + "CrudTest.createOne(api)", ", ") + ")");
    }

    void run() throws IOException {
        Map<Path, String> files = new LinkedHashMap<>();
        String M = model;

        files.put(src("domain", "main", "model/" + M), model());
        files.put(src("domain", "main", "port/api/" + M + "ServicePort"), servicePort());
        files.put(src("domain", "main", "port/spi/" + M + "PersistencePort"), persistencePort());
        files.put(src("domain", "main", "service/" + M + "Service"), service());
        files.put(src("domain", "test", "service/" + M + "ServiceTest"), serviceTest());

        files.put(src("infrastructure", "main", "adapter/" + M + "Entity"), entity());
        files.put(src("infrastructure", "main", "adapter/" + M + "SpringDataRepository"), springDataRepository());
        files.put(src("infrastructure", "main", "adapter/" + M + "JpaAdapter"), jpaAdapter());

        files.put(src("application", "main", "controller/" + M + "Request"), request());
        files.put(src("application", "main", "controller/" + M + "Response"), response());
        files.put(src("application", "main", "controller/" + M + "Controller"), controller());

        files.put(src("launcher", "main", M + "Configuration"), configuration());
        files.put(src("launcher", "test", M + "CrudTest"), functionalTest());

        Path migrations = root.resolve("launcher/src/main/resources/db/migration");
        String table = vars.get("table");
        try (Stream<Path> existing = Files.exists(migrations) ? Files.list(migrations) : Stream.empty()) {
            List<Path> clash = existing.filter(p -> p.getFileName().toString().endsWith("__create_" + table + ".sql")).toList();
            if (!clash.isEmpty()) fail("Une migration crée déjà la table « " + table + " » : " + clash.get(0).getFileName() + " — rien n'a été écrit.");
        }
        String version = nextMigrationVersion(migrations);
        files.put(migrations.resolve("V" + version + "__create_" + table + ".sql"), migration());

        List<Path> existing = files.keySet().stream().filter(Files::exists).toList();
        if (!existing.isEmpty()) {
            fail("Fichiers déjà présents, rien n'a été écrit :\n  "
                    + existing.stream().map(p -> root.relativize(p).toString()).collect(Collectors.joining("\n  ")));
        }

        for (Map.Entry<Path, String> file : files.entrySet()) {
            Files.createDirectories(file.getKey().getParent());
            Files.writeString(file.getKey(), file.getValue());
            System.out.println("  + " + root.relativize(file.getKey()));
        }
        if ("public".equals(access)) addPublicPaths();

        String path = "/" + vars.get("path");
        System.out.println("""

                Module %s généré (%d fichiers). Endpoints (%sController) :
                  POST   %s                      créer      → 201
                  GET    %s?page=0&size=20       lister     → 200
                  GET    %s/{id}                 lire       → 200 | 404
                  PUT    %s/{id}                 remplacer  → 200 | 404
                  DELETE %s/{id}                 supprimer  → 204 | 404 (suppression logique)

                Ensuite : ./hexa test   (puis ajoutez vos règles métier dans %sService.java)"""
                .formatted(M, files.size(), M, path, path, path, path, path, M));
        if (access != null) {
            System.out.println("Accès : " + switch (access) {
                case "roles" -> "rôles " + vars.get("role") + ":read|create|update|delete, donnés au profil admin "
                        + "(autres profils : PUT /profiles/{code}).";
                case "authenticated" -> "tout compte connecté.";
                default -> "public (app.auth.public-paths).";
            });
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Gabarits. {{x}} est remplacé par vars.get("x").

    String model() {
        return render("""
                package {{BASE}}.{{pkg}}.model;

                %s
                /**
                 * {{M}} — modèle du domaine (généré). Les invariants métier se placent dans le constructeur compact :
                 * un {{M}} invalide ne doit pas pouvoir exister.
                 */
                public record {{M}}(UUID id, {{recordParams}}) {

                    public {{M}} {
                        Objects.requireNonNull(id, "id");
                {{requireNonNull}}
                    }
                }
                """, imports(true, "java.util.Objects", "java.util.UUID"));
    }

    String servicePort() {
        return render("""
                package {{BASE}}.{{pkg}}.port.api;

                %s
                /**
                 * Port API des {{M}} (généré) : ce que le contrôleur (ou un handler de message) peut demander au domaine.
                 * Implémenté par {@code {{M}}Service}. Nouvelle opération métier → nouvelle méthode ici.
                 */
                public interface {{M}}ServicePort {

                    /** Données d'un {{M}} à créer ou à remplacer. */
                    record Command({{params}}) {}

                    /** Référence inconnue → {@link {{BASE}}.common.exception.BusinessRuleException} (422). */
                    {{M}} create(Command command);

                    /** Inconnu → {@link {{BASE}}.common.exception.NotFoundException} (404). */
                    {{M}} get(UUID id);

                    Page<{{M}}> list(PageQuery query);

                    /** Remplacement complet. Inconnu → 404 ; référence inconnue → 422. */
                    {{M}} update(UUID id, Command command);

                    /** Inconnu → 404 ; encore référencé ailleurs → 409. */
                    void delete(UUID id);
                }
                """, imports(true, "{{BASE}}.common.model.Page", "{{BASE}}.common.model.PageQuery",
                "{{BASE}}.{{pkg}}.model.{{M}}", "java.util.UUID"));
    }

    String persistencePort() {
        return render("""
                package {{BASE}}.{{pkg}}.port.spi;

                %s
                /**
                 * Port SPI de persistance des {{M}} (généré) : ce que le domaine demande à la base.
                 * Implémenté dans infrastructure par {@code {{M}}JpaAdapter}. Requêtes métier (findByEmail…) : ici.
                 */
                public interface {{M}}PersistencePort extends CrudPersistencePort<{{M}}, UUID> {
                }
                """, imports(false, "{{BASE}}.common.port.spi.CrudPersistencePort", "{{BASE}}.{{pkg}}.model.{{M}}", "java.util.UUID"));
    }

    String service() {
        return render("""
                package {{BASE}}.{{pkg}}.service;

                %s
                /** Logique métier des {{M}} (généré) : implémente le port API, s'appuie sur les ports SPI. */
                public final class {{M}}Service implements {{M}}ServicePort {

                    private final {{M}}PersistencePort {{ms}};
                {{refCtorFields}}
                    public {{M}}Service({{M}}PersistencePort {{ms}}{{refCtorParams}}) {
                        this.{{ms}} = {{ms}};{{refCtorAssign}}
                    }

                    @Override
                    public {{M}} create(Command command) {
                {{refChecks}}        return {{ms}}.save(new {{M}}(UUID.randomUUID(), {{commandArgs}}));
                    }

                    @Override
                    public {{M}} get(UUID id) {
                        return {{ms}}.findById(id).orElseThrow(() -> new NotFoundException("{{M}}", id));
                    }

                    @Override
                    public Page<{{M}}> list(PageQuery query) {
                        return {{ms}}.findAll(query);
                    }

                    @Override
                    public {{M}} update(UUID id, Command command) {
                        if (!{{ms}}.existsById(id)) throw new NotFoundException("{{M}}", id);
                {{refChecks}}        return {{ms}}.save(new {{M}}(id, {{commandArgs}}));
                    }

                    @Override
                    public void delete(UUID id) {
                        if (!{{ms}}.existsById(id)) throw new NotFoundException("{{M}}", id);
                        {{ms}}.deleteById(id);
                    }
                }
                """, imports(false, withRefs("{{BASE}}.common.exception.NotFoundException", "{{BASE}}.common.model.Page",
                "{{BASE}}.common.model.PageQuery", "{{BASE}}.{{pkg}}.model.{{M}}", "{{BASE}}.{{pkg}}.port.api.{{M}}ServicePort",
                "{{BASE}}.{{pkg}}.port.spi.{{M}}PersistencePort", "java.util.UUID")));
    }

    String serviceTest() {
        String refFakes = join(refModels, r -> """

                    /** Fausse persistance de {{R}} : connaît KNOWN_REFERENCE, et tout ce qu'on y enregistre. */
                    static class InMemory{{R}}Persistence extends InMemoryCrudPersistence<{{R}}, UUID> implements {{R}}PersistencePort {
                        InMemory{{R}}Persistence() {
                            super({{R}}::id);
                        }

                        @Override
                        public boolean existsById(UUID id) {
                            return KNOWN_REFERENCE.equals(id) || super.existsById(id);
                        }
                    }
                """.replace("{{R}}", r), "");
        String refTest = refFields.isEmpty() ? "" : """

                    @Test
                    void an_unknown_reference_is_refused() {
                        assertThatThrownBy(() -> service.create(new Command({{badRefSamples}})))
                                .isInstanceOf(BusinessRuleException.class)
                                .hasMessageContaining("{{firstRef}}");
                    }
                """.replace("{{badRefSamples}}", badRefSamples()).replace("{{firstRef}}", refFields.get(0).ref());
        List<String> extra = new ArrayList<>(List.of("{{BASE}}.common.exception.NotFoundException", "{{BASE}}.common.model.Page",
                "{{BASE}}.common.model.PageQuery", "{{BASE}}.common.fake.InMemoryCrudPersistence", "{{BASE}}.{{pkg}}.model.{{M}}",
                "{{BASE}}.{{pkg}}.port.api.{{M}}ServicePort.Command", "{{BASE}}.{{pkg}}.port.spi.{{M}}PersistencePort",
                "org.junit.jupiter.api.Test", "java.util.UUID"));
        for (String r : refModels) {
            extra.add("{{BASE}}." + r.toLowerCase() + ".model." + r);
            extra.add("{{BASE}}." + r.toLowerCase() + ".port.spi." + r + "PersistencePort");
        }
        if (!refFields.isEmpty()) extra.add("{{BASE}}.common.exception.BusinessRuleException");

        return render("""
                package {{BASE}}.{{pkg}}.service;

                %s
                import static org.assertj.core.api.Assertions.assertThat;
                import static org.assertj.core.api.Assertions.assertThatThrownBy;

                /** Tests unitaires de {{M}}Service (générés) : sans Spring, avec une persistance en mémoire (pas de mock). */
                class {{M}}ServiceTest {

                    static final UUID KNOWN_REFERENCE = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

                    static class InMemory{{M}}Persistence extends InMemoryCrudPersistence<{{M}}, UUID> implements {{M}}PersistencePort {
                        InMemory{{M}}Persistence() {
                            super({{M}}::id);
                        }
                    }
                """ + refFakes + """

                    private final InMemory{{M}}Persistence {{ms}} = new InMemory{{M}}Persistence();
                    private final {{M}}Service service = new {{M}}Service({{ms}}{{refFakeArgs}});

                    private {{M}} create() {
                        return service.create(new Command({{javaSamples}}));
                    }

                    @Test
                    void create_assigns_an_id_and_persists() {
                        {{M}} created = create();

                        assertThat(created.id()).isNotNull();
                        assertThat(service.get(created.id())).isEqualTo(created);
                    }

                    @Test
                    void get_of_an_unknown_id_is_not_found() {
                        assertThatThrownBy(() -> service.get(UUID.randomUUID())).isInstanceOf(NotFoundException.class);
                    }

                    @Test
                    void list_returns_the_requested_page() {
                        create();
                        create();
                        create();

                        Page<{{M}}> page = service.list(PageQuery.of(0, 2));

                        assertThat(page.items()).hasSize(2);
                        assertThat(page.totalElements()).isEqualTo(3);
                        assertThat(page.totalPages()).isEqualTo(2);
                    }

                    @Test
                    void update_replaces_the_data_and_keeps_the_id() {
                        {{M}} created = create();

                        {{M}} updated = service.update(created.id(), new Command({{javaSamples}}));

                        assertThat(updated.id()).isEqualTo(created.id());
                        assertThat({{ms}}.findAll(PageQuery.of(0, 10)).totalElements()).isEqualTo(1);
                    }

                    @Test
                    void update_of_an_unknown_id_is_not_found() {
                        assertThatThrownBy(() -> service.update(UUID.randomUUID(), new Command({{javaSamples}})))
                                .isInstanceOf(NotFoundException.class);
                    }

                    @Test
                    void delete_removes_it() {
                        {{M}} created = create();

                        service.delete(created.id());

                        assertThat({{ms}}.existsById(created.id())).isFalse();
                    }

                    @Test
                    void delete_of_an_unknown_id_is_not_found() {
                        assertThatThrownBy(() -> service.delete(UUID.randomUUID())).isInstanceOf(NotFoundException.class);
                    }
                """ + refTest + """
                }
                """, imports(true, extra.toArray(String[]::new)));
    }

    String entity() {
        return render("""
                package {{BASE}}.{{pkg}}.adapter;

                %s
                /**
                 * Entité JPA de {{M}} (générée). Ne sort jamais d'infrastructure : convertie par {@link #from} / {@link #toModel}.
                 * La table est créée par la migration Flyway {@code db/migration/V*__create_{{table}}.sql}.
                 */
                @Entity
                @Table(name = "{{table}}")
                class {{M}}Entity extends AuditableEntity {

                    @Id
                    private UUID id;

                {{entityFields}}

                    protected {{M}}Entity() {
                        // requis par JPA
                    }

                    private {{M}}Entity(UUID id, {{params}}) {
                        this.id = id;
                {{entityAssign}}
                    }

                    static {{M}}Entity from({{M}} model) {
                        return new {{M}}Entity(model.id(), {{modelArgs}});
                    }

                    {{M}} toModel() {
                        return new {{M}}(id, {{args}});
                    }
                }
                """, imports(true, "{{BASE}}.common.adapter.persistence.AuditableEntity", "{{BASE}}.{{pkg}}.model.{{M}}",
                "jakarta.persistence.Column", "jakarta.persistence.Entity", "jakarta.persistence.Id",
                "jakarta.persistence.Table", "java.util.UUID"));
    }

    String springDataRepository() {
        return render("""
                package {{BASE}}.{{pkg}}.adapter;

                %s
                /** Repository Spring Data (généré). Détail technique de l'adaptateur : invisible du domaine. */
                interface {{M}}SpringDataRepository extends JpaRepository<{{M}}Entity, UUID> {
                }
                """, imports(false, "org.springframework.data.jpa.repository.JpaRepository", "java.util.UUID"));
    }

    String jpaAdapter() {
        return render("""
                package {{BASE}}.{{pkg}}.adapter;

                %s
                /** Adaptateur : implémente le port SPI {@link {{M}}PersistencePort} avec JPA (généré). Requêtes spécifiques : ici. */
                @Repository
                class {{M}}JpaAdapter extends JpaCrudAdapter<{{M}}, {{M}}Entity, UUID> implements {{M}}PersistencePort {

                    {{M}}JpaAdapter({{M}}SpringDataRepository jpa) {
                        super(jpa);
                    }

                    @Override
                    protected {{M}}Entity toEntity({{M}} model) {
                        return {{M}}Entity.from(model);
                    }

                    @Override
                    protected {{M}} toModel({{M}}Entity entity) {
                        return entity.toModel();
                    }
                }
                """, imports(false, "{{BASE}}.common.adapter.persistence.JpaCrudAdapter", "{{BASE}}.{{pkg}}.model.{{M}}",
                "{{BASE}}.{{pkg}}.port.spi.{{M}}PersistencePort", "org.springframework.stereotype.Repository", "java.util.UUID"));
    }

    String migration() {
        List<String> columns = new ArrayList<>();
        columns.add("\"id\" ${uuid} PRIMARY KEY");
        for (Field f : fields) {
            columns.add("\"" + f.column() + "\" " + f.t().sql() + " NOT NULL"
                    + (f.ref() != null ? " REFERENCES \"" + f.refTable() + "\" (\"id\")" : ""));
        }
        columns.add("\"created_at\" ${instant}");
        columns.add("\"updated_at\" ${instant}");
        columns.add("\"deleted_at\" ${instant}");   // suppression logique (AuditableEntity)

        StringBuilder sql = new StringBuilder("-- Module " + model + " (généré). Une migration appliquée ne se modifie plus : en ajouter une nouvelle.\n"
                + "-- ${uuid}, ${instant}… : le type de la base connectée (DatabaseConfiguration) — la même migration sert partout.\n");
        sql.append("CREATE TABLE \"").append(vars.get("table")).append("\" (\n    ")
                .append(String.join(",\n    ", columns)).append("\n);\n");
        // Toute clé étrangère est indexée : sinon chaque suppression du parent parcourt toute la table.
        for (Field f : refFields) {
            String table = vars.get("table");
            sql.append("CREATE INDEX \"idx_").append(table).append("_").append(f.column()).append("\" ON \"")
                    .append(table).append("\" (\"").append(f.column()).append("\");\n");
        }
        if ("roles".equals(access)) {
            String role = vars.get("role");
            sql.append("\n-- Accès par rôle (outil auth) : donnés au profil admin ; aux autres profils par l'API (PUT /profiles/{code}).\n");
            Map<String, String> actions = new LinkedHashMap<>();
            actions.put("read", "Lire les " + vars.get("Ms"));
            actions.put("create", "Créer des " + vars.get("Ms"));
            actions.put("update", "Modifier les " + vars.get("Ms"));
            actions.put("delete", "Supprimer des " + vars.get("Ms"));
            actions.forEach((action, text) -> sql.append("INSERT INTO \"roles\" (\"code\", \"description\") VALUES ('")
                    .append(role).append(':').append(action).append("', '").append(text).append("');\n"));
            actions.keySet().forEach(action -> sql.append("INSERT INTO \"profile_roles\" (\"profile_code\", \"role_code\") VALUES ('admin', '")
                    .append(role).append(':').append(action).append("');\n"));
        }
        return sql.toString();
    }

    String request() {
        List<String> extra = new ArrayList<>(fields.stream().map(f -> "jakarta.validation.constraints." + f.t().constraint()).distinct().toList());
        extra.add("{{BASE}}.{{pkg}}.port.api.{{M}}ServicePort");
        String params = join(fields, f -> " * @param " + f.name() + " " + (f.ref() != null
                ? "identifiant d'un " + f.ref() + " existant"
                : f.t().constraint().equals("NotBlank") ? "obligatoire, non vide" : "obligatoire")
                + ". Ex. {@code " + docExample(f) + "}", "\n");
        return render("""
                package {{BASE}}.{{pkg}}.controller;

                %s
                // Généré. La Javadoc ci-dessous est publique (doc d'API /docs) ; la validation se fait ici (sinon 400).
                /**
                 * Données d'un {{M}}, pour le créer ou le remplacer.
                 *
                {{requestParams}}
                 */
                public record {{M}}Request({{validatedParams}}) {

                    {{M}}ServicePort.Command toCommand() {
                        return new {{M}}ServicePort.Command({{args}});
                    }
                }
                """.replace("{{requestParams}}", params), imports(true, extra.toArray(String[]::new)));
    }

    String response() {
        String params = " * @param id identifiant, attribué par le serveur. Ex. {@code " + SAMPLE_ID + "}"
                + join(fields, f -> "\n * @param " + f.name() + (f.ref() != null ? " identifiant du " + f.ref() + " référencé." : "")
                + " Ex. {@code " + docExample(f) + "}", "");
        return render("""
                package {{BASE}}.{{pkg}}.controller;

                %s
                // Généré. Découplé du modèle : le domaine peut évoluer sans casser les clients. Javadoc publique (/docs).
                /**
                 * Un {{M}}.
                 *
                {{responseParams}}
                 */
                public record {{M}}Response(UUID id, {{recordParams}}) {

                    static {{M}}Response from({{M}} model) {
                        return new {{M}}Response(model.id(), {{modelArgs}});
                    }
                }
                """.replace("{{responseParams}}", params), imports(true, "{{BASE}}.{{pkg}}.model.{{M}}", "java.util.UUID"));
    }

    String controller() {
        boolean refs = !refFields.isEmpty();
        String refDoc = refs ? "\n     * @throws BusinessRuleException " + join(refModels, r -> "un " + r, " ou ") + " référencé n'existe pas" : "";
        String refSig = refs ? ", BusinessRuleException" : "";
        List<String> extra = new ArrayList<>(List.of("{{BASE}}.common.controller.PageResponse", "{{BASE}}.common.model.PageQuery",
                "{{BASE}}.common.exception.NotFoundException",
                "{{BASE}}.{{pkg}}.model.{{M}}", "{{BASE}}.{{pkg}}.port.api.{{M}}ServicePort",
                "jakarta.validation.Valid", "org.springframework.http.HttpStatus", "org.springframework.http.ResponseEntity",
                "org.springframework.web.bind.annotation.DeleteMapping", "org.springframework.web.bind.annotation.GetMapping",
                "org.springframework.web.bind.annotation.PathVariable", "org.springframework.web.bind.annotation.PostMapping",
                "org.springframework.web.bind.annotation.PutMapping", "org.springframework.web.bind.annotation.RequestBody",
                "org.springframework.web.bind.annotation.RequestMapping", "org.springframework.web.bind.annotation.RequestParam",
                "org.springframework.web.bind.annotation.ResponseStatus", "org.springframework.web.bind.annotation.RestController",
                "java.net.URI", "java.util.UUID"));
        if (refs) extra.add("{{BASE}}.common.exception.BusinessRuleException");
        if ("roles".equals(access)) extra.add("org.springframework.security.access.prepost.PreAuthorize");
        return render("""
                package {{BASE}}.{{pkg}}.controller;

                %s
                // Généré. La Javadoc de ce fichier EST la documentation publique de l'API (/docs) : la tenir à jour
                // en ajoutant des règles (docs/API-DOC.md).
                /**
                 * Les {{Ms}}.
                 *
                 * Liste paginée, création, lecture, remplacement complet et suppression. Un {{M}} encore référencé par
                 * d'autres données ne peut pas être supprimé.
                 */
                @RestController
                @RequestMapping("/{{path}}")
                public class {{M}}Controller {

                    private final {{M}}ServicePort {{ms}};

                    public {{M}}Controller({{M}}ServicePort {{ms}}) {
                        this.{{ms}} = {{ms}};
                    }

                    /**
                     * Créer un {{M}}.
                     *
                     * L'URL du {{M}} créé est dans l'en-tête {@code Location}.
                     *
                     * @param request les données du {{M}}
                     * @return le {{M}} créé, avec son identifiant{{refDoc}}
                     */
                    @PostMapping
                    @ResponseStatus(HttpStatus.CREATED)
                    {{preCreate}}public ResponseEntity<{{M}}Response> create{{M}}(@Valid @RequestBody {{M}}Request request){{refSigCreate}} {
                        {{M}} created = {{ms}}.create(request.toCommand());
                        return ResponseEntity.created(URI.create("/{{path}}/" + created.id())).body({{M}}Response.from(created));
                    }

                    /**
                     * Lister les {{Ms}}, page par page.
                     *
                     * Du plus ancien au plus récent.
                     *
                     * @param page numéro de page, à partir de 0. Ex. {@code 0}
                     * @param size taille de page, de 1 à 100. Ex. {@code 20}
                     * @return la page demandée
                     */
                    @GetMapping
                    {{preRead}}public PageResponse<{{M}}Response> list{{Ms}}(@RequestParam(defaultValue = "0") int page,
                                                                @RequestParam(defaultValue = "20") int size) {
                        return PageResponse.from({{ms}}.list(PageQuery.of(page, size)), {{M}}Response::from);
                    }

                    /**
                     * Lire un {{M}}.
                     *
                     * @param id identifiant du {{M}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                     * @return le {{M}}
                     * @throws NotFoundException aucun {{M}} avec cet identifiant
                     */
                    @GetMapping("/{id}")
                    {{preRead}}public {{M}}Response get{{M}}(@PathVariable UUID id) throws NotFoundException {
                        return {{M}}Response.from({{ms}}.get(id));
                    }

                    /**
                     * Remplacer un {{M}}.
                     *
                     * Remplacement complet : tous les champs sont requis.
                     *
                     * @param id      identifiant du {{M}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                     * @param request les nouvelles données
                     * @return le {{M}} modifié
                     * @throws NotFoundException aucun {{M}} avec cet identifiant{{refDoc}}
                     */
                    @PutMapping("/{id}")
                    {{preUpdate}}public {{M}}Response update{{M}}(@PathVariable UUID id, @Valid @RequestBody {{M}}Request request)
                            throws NotFoundException{{refSig}} {
                        return {{M}}Response.from({{ms}}.update(id, request.toCommand()));
                    }

                    /**
                     * Supprimer un {{M}}.
                     *
                     * Le {{M}} n'est plus visible dans l'API, mais il est conservé (suppression logique) : les données
                     * qui le référencent gardent leur référence. Il ne peut plus être référencé à nouveau.
                     *
                     * @param id identifiant du {{M}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                     * @return le {{M}} est supprimé
                     * @throws NotFoundException aucun {{M}} avec cet identifiant
                     */
                    @DeleteMapping("/{id}")
                    @ResponseStatus(HttpStatus.NO_CONTENT)
                    {{preDelete}}public void delete{{M}}(@PathVariable UUID id) throws NotFoundException {
                        {{ms}}.delete(id);
                    }
                }
                """.replace("{{refDoc}}", refDoc)
                .replace("{{refSigCreate}}", refs ? " throws BusinessRuleException" : "")
                .replace("{{refSig}}", refSig), imports(false, extra.toArray(String[]::new)));
    }

    String configuration() {
        List<String> extra = new ArrayList<>(List.of("{{BASE}}.{{pkg}}.port.api.{{M}}ServicePort",
                "{{BASE}}.{{pkg}}.port.spi.{{M}}PersistencePort", "{{BASE}}.{{pkg}}.service.{{M}}Service",
                "org.springframework.context.annotation.Bean", "org.springframework.context.annotation.Configuration"));
        for (String r : refModels) extra.add("{{BASE}}." + r.toLowerCase() + ".port.spi." + r + "PersistencePort");
        return render("""
                package {{BASE}}.{{pkg}};

                %s
                /** Câblage du module {{pkg}} (généré) : le service du domaine devient un bean et reçoit ses ports SPI. */
                @Configuration
                public class {{M}}Configuration {

                    @Bean
                    {{M}}ServicePort {{m}}Service({{M}}PersistencePort {{ms}}{{refCtorParams}}) {
                        return new {{M}}Service({{ms}}{{refArgs}});
                    }
                }
                """, imports(false, extra.toArray(String[]::new)));
    }

    String functionalTest() {
        String refTests = refFields.isEmpty() ? "" : """

                    @Test
                    void an_unknown_reference_is_422() throws Exception {
                        Reply reply = send("POST", PATH, BODY.formatted({{randomRefs}}));

                        assertThat(reply.status()).isEqualTo(422);
                    }

                    @Test
                    void a_deleted_{{firstRefLower}}_stays_referenced_but_cannot_be_referenced_again() throws Exception {
                        String referencedId = {{FirstRef}}CrudTest.createOne(this);
                        Reply created = send("POST", PATH, BODY.formatted({{refsWithFirst}}));
                        assertThat(created.status()).isEqualTo(201);

                        assertThat(send("DELETE", {{FirstRef}}CrudTest.PATH + "/" + referencedId, null).status()).isEqualTo(204);

                        Reply kept = get(PATH + "/" + created.body().get("id").asString());
                        assertThat(kept.body().get("{{firstRefField}}").asString()).isEqualTo(referencedId);
                        assertThat(send("POST", PATH, BODY.formatted({{refsWithFirst}})).status()).isEqualTo(422);
                    }
                """.replace("{{randomRefs}}", join(refFields, f -> "UUID.randomUUID()", ", "))
                .replace("{{FirstRef}}", refFields.isEmpty() ? "" : refFields.get(0).ref())
                .replace("{{firstRefLower}}", refFields.isEmpty() ? "" : separated(refFields.get(0).ref(), "_"))
                .replace("{{firstRefField}}", refFields.isEmpty() ? "" : refFields.get(0).name())
                .replace("{{refsWithFirst}}", refsWithFirst());
        List<String> extra = new ArrayList<>(List.of("{{BASE}}.FunctionalTest", "org.junit.jupiter.api.Test",
                "tools.jackson.databind.JsonNode", "java.util.List", "java.util.UUID",
                "org.springframework.beans.factory.annotation.Autowired", "org.springframework.jdbc.core.JdbcTemplate"));
        for (String r : refModels) extra.add("{{BASE}}." + r.toLowerCase() + "." + r + "CrudTest");
        if ("roles".equals(access)) extra.add("{{BASE}}.auth.TestAuthentication");

        return render("""
                package {{BASE}}.{{pkg}};

                %s
                import static org.assertj.core.api.Assertions.assertThat;

                /**
                 * Test fonctionnel du CRUD {{M}} (généré) : tout le cycle de vie, en HTTP, sur l'application réelle.
                 * {@link #createOne} et {@link #PATH} sont publics : les modules qui référencent {{M}} s'en servent.
                 */
                public class {{M}}CrudTest extends FunctionalTest {

                    public static final String PATH = "/{{path}}";

                    /** Corps valide. Chaque {@code %s} est l'id d'un modèle référencé. */
                    static final String BODY = \"""
                            {{jsonBody}}
                            \""";

                    private static final List<String> FIELDS = List.of({{fieldNames}});

                    @Autowired
                    JdbcTemplate jdbc;

                    /** Crée un {{M}} (et ce qu'il référence) via l'API ; retourne son id. */
                    public static String createOne(FunctionalTest api) throws Exception {
                        Reply reply = api.send("POST", PATH, body(api));
                        assertThat(reply.status()).as(reply.raw().body()).isEqualTo(201);
                        return reply.body().get("id").asString();
                    }

                    static String body(FunctionalTest api) throws Exception {
                        return BODY{{bodyArgs}};
                    }

                    @Test
                    void full_lifecycle() throws Exception {
                        String body = body(this);
                        JsonNode expected = json(body);

                        Reply created = send("POST", PATH, body);
                        assertThat(created.status()).as(created.raw().body()).isEqualTo(201);
                        String id = created.body().get("id").asString();
                        assertThat(created.raw().headers().firstValue("Location")).hasValue(PATH + "/" + id);

                        Reply fetched = get(PATH + "/" + id);
                        assertThat(fetched.status()).isEqualTo(200);
                        for (String field : FIELDS) {
                            assertThat(fetched.body().get(field)).as(field).isEqualTo(expected.get(field));
                        }

                        Reply listed = get(PATH + "?page=0&size=10");
                        assertThat(listed.status()).isEqualTo(200);
                        assertThat(listed.body().get("totalElements").asLong()).isPositive();

                        Reply updated = send("PUT", PATH + "/" + id, body(this));
                        assertThat(updated.status()).as(updated.raw().body()).isEqualTo(200);
                        assertThat(updated.body().get("id").asString()).isEqualTo(id);

                        assertThat(send("DELETE", PATH + "/" + id, null).status()).isEqualTo(204);
                        assertThat(get(PATH + "/" + id).status()).isEqualTo(404);
                        // Suppression logique : la ligne reste en base, datée.
                        assertThat(jdbc.queryForObject("SELECT \\"deleted_at\\" IS NOT NULL FROM \\"{{table}}\\" WHERE \\"id\\" = ?",
                                Boolean.class, UUID.fromString(id))).isTrue();
                    }

                    @Test
                    void an_invalid_body_is_400_with_field_errors() throws Exception {
                        Reply reply = send("POST", PATH, "{}");

                        assertThat(reply.status()).isEqualTo(400);
                        assertThat(reply.body().at("/errors/{{firstField}}").isMissingNode()).isFalse();
                    }

                    @Test
                    void an_unknown_id_is_404() throws Exception {
                        assertThat(get(PATH + "/00000000-0000-0000-0000-000000000000").status()).isEqualTo(404);
                        assertThat(send("DELETE", PATH + "/00000000-0000-0000-0000-000000000000", null).status()).isEqualTo(404);
                    }
                """ + refTests + accessTests() + """
                }
                """, imports(false, extra.toArray(String[]::new)));
    }

    /** Outil auth : qui passe (anonyme, compte sans le rôle). */
    String accessTests() {
        if (access == null) return "";
        return switch (access) {
            case "roles" -> """

                    @Test
                    void access_needs_a_token_and_the_role() throws Exception {
                        assertThat(anonymous().get(PATH).status()).isEqualTo(401);

                        as(TestAuthentication.userToken(this, "{{pkg}}-" + UUID.randomUUID() + "@example.com"));
                        assertThat(get(PATH).status()).as("{{role}}:read missing").isEqualTo(403);
                    }
                """;
            case "authenticated" -> """

                    @Test
                    void access_needs_a_token() throws Exception {
                        assertThat(anonymous().get(PATH).status()).isEqualTo(401);
                    }
                """;
            default -> """

                    @Test
                    void access_is_public() throws Exception {
                        assertThat(anonymous().get(PATH).status()).isEqualTo(200);
                    }
                """;
        };
    }

    static final String CONFIG = "launcher/src/main/resources/application.yaml";

    /** Module public : ses chemins dans app.auth.public-paths, entre repères (retirés avec le module). */
    void addPublicPaths() throws IOException {
        Path config = root.resolve(CONFIG);
        String text = Files.readString(config);
        Matcher anchor = Pattern.compile("(?m)^([ \\t]*)# hexa:anchor public-paths$").matcher(text);
        if (!anchor.find()) fail(CONFIG + " : repère « hexa:anchor public-paths » introuvable (outil auth).");
        String indent = anchor.group(1);
        String block = indent + "# hexa:begin module-" + vars.get("pkg") + "\n"
                + indent + "- /" + vars.get("path") + "\n" + indent + "- /" + vars.get("path") + "/**\n"
                + indent + "# hexa:end module-" + vars.get("pkg") + "\n";
        Files.writeString(config, text.substring(0, anchor.start()) + block + text.substring(anchor.start()));
        System.out.println("  ~ " + CONFIG + "  (app.auth.public-paths)");
    }

    // ------------------------------------------------------------------------------------------------
    // Suppression d'un module

    static void remove(Path root, String base, String model, boolean yes) throws IOException {
        String pkg = model.toLowerCase();
        String packagePath = base.replace('.', '/') + "/" + pkg;
        List<Path> dirs = new ArrayList<>();
        for (String module : List.of("domain", "application", "infrastructure", "launcher")) {
            for (String scope : List.of("main", "test")) {
                Path dir = root.resolve(module).resolve("src").resolve(scope).resolve("java").resolve(packagePath);
                if (Files.isDirectory(dir)) dirs.add(dir);
            }
        }
        if (dirs.isEmpty()) fail("Aucun module « " + model + " » trouvé (packages " + base + "." + pkg + ").");

        List<Path> migrations = new ArrayList<>();
        Path entity = src(root, base, pkg, "infrastructure", "main", "adapter/" + model + "Entity");
        Path migrationDir = root.resolve("launcher/src/main/resources/db/migration");
        if (Files.exists(entity) && Files.isDirectory(migrationDir)) {
            String table = tableOf(entity);
            try (Stream<Path> files = Files.list(migrationDir)) {
                files.filter(p -> p.getFileName().toString().endsWith("__create_" + table + ".sql")).forEach(migrations::add);
            }
        }

        // Un autre module qui importe celui-ci ne compilerait plus : on refuse plutôt que de casser le build.
        String importPrefix = "import " + base + "." + pkg + ".";
        List<String> dependents = new ArrayList<>();
        for (String module : List.of("domain", "application", "infrastructure", "launcher")) {
            Path src = root.resolve(module).resolve("src");
            if (!Files.isDirectory(src)) continue;
            try (Stream<Path> files = Files.walk(src)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    if (dirs.stream().anyMatch(file::startsWith)) continue;
                    if (Files.readString(file).contains(importPrefix)) dependents.add(root.relativize(file).toString());
                }
            }
        }
        if (!dependents.isEmpty()) {
            fail("Impossible : ces fichiers utilisent encore le module " + model + " (retirez d'abord la référence) :\n  "
                    + String.join("\n  ", dependents));
        }

        System.out.println("Seront supprimés (y compris tout code ajouté à la main dans ces dossiers) :");
        dirs.forEach(d -> System.out.println("  - " + root.relativize(d) + "/"));
        migrations.forEach(m -> System.out.println("  - " + root.relativize(m)));
        if (!migrations.isEmpty()) {
            System.out.println("\n⚠️  Si cette migration a déjà été appliquée sur une base partagée (recette, prod), ne la supprimez pas :"
                    + "\n    ajoutez plutôt une migration « DROP TABLE ». Supprimer est sans risque en dev (H2 en mémoire).");
        }

        if (!yes) {
            if (System.console() == null) fail("\nAjoutez --yes pour confirmer (aucune console interactive).");
            String answer = System.console().readLine("\nConfirmer la suppression ? [o/N] ");
            if (answer == null || !answer.trim().toLowerCase().startsWith("o")) fail("Annulé, rien n'a été supprimé.");
        }

        for (Path dir : dirs) {
            try (Stream<Path> walk = Files.walk(dir)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        for (Path m : migrations) Files.delete(m);
        Path config = root.resolve(CONFIG);
        if (Files.exists(config)) {
            String text = Files.readString(config);
            String cleaned = text.replaceAll("(?m)^[ \\t]*# hexa:begin module-" + pkg + "\\R(?s:.*?)^[ \\t]*# hexa:end module-" + pkg + "\\R", "");
            if (!cleaned.equals(text)) Files.writeString(config, cleaned);
        }
        System.out.println("Module " + model + " supprimé. Ensuite : ./hexa test");
    }

    // ------------------------------------------------------------------------------------------------

    /** Remplace %s par les imports, puis {{x}} par les variables. */
    String render(String template, String imports) {
        return substitute(template.replaceFirst("%s\n", Matcher.quoteReplacement(imports)));
    }

    String substitute(String text) {
        for (Map.Entry<String, String> v : vars.entrySet()) text = text.replace("{{" + v.getKey() + "}}", v.getValue());
        return text;
    }

    /** Bloc d'imports trié, suivi d'une ligne vide. {@code withFieldTypes} ajoute ceux des types des champs. */
    String imports(boolean withFieldTypes, String... names) {
        Set<String> all = new TreeSet<>();
        for (String name : names) all.add(substitute(name));
        if (withFieldTypes) fields.stream().map(f -> f.t().importName()).filter(n -> n != null).forEach(all::add);
        return all.stream().map(n -> "import " + n + ";\n").collect(Collectors.joining()) + "\n";
    }

    /** Imports + ceux des ports de persistance référencés et de BusinessRuleException s'il y a des références. */
    String[] withRefs(String... names) {
        List<String> all = new ArrayList<>(List.of(names));
        for (String r : refModels) all.add("{{BASE}}." + r.toLowerCase() + ".port.spi." + r + "PersistencePort");
        if (!refFields.isEmpty()) all.add("{{BASE}}.common.exception.BusinessRuleException");
        return all.toArray(String[]::new);
    }

    static final String SAMPLE_ID = "3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10";

    /** Valeurs plausibles pour la doc d'API (exemples affichés par Scalar), devinées d'après le nom du champ. */
    static final Map<String, String> TEXT_EXAMPLES = new LinkedHashMap<>();
    static {
        TEXT_EXAMPLES.put("email", "alice.martin@example.com");
        TEXT_EXAMPLES.put("firstname", "Alice");
        TEXT_EXAMPLES.put("lastname", "Martin");
        TEXT_EXAMPLES.put("username", "alice.martin");
        TEXT_EXAMPLES.put("name", "Alice Martin");
        TEXT_EXAMPLES.put("title", "Premier article");
        TEXT_EXAMPLES.put("label", "Nouveautés");
        TEXT_EXAMPLES.put("description", "Une courte description");
        TEXT_EXAMPLES.put("content", "Le texte complet…");
        TEXT_EXAMPLES.put("phone", "+33 6 12 34 56 78");
        TEXT_EXAMPLES.put("url", "https://example.com");
        TEXT_EXAMPLES.put("city", "Lyon");
        TEXT_EXAMPLES.put("country", "France");
        TEXT_EXAMPLES.put("address", "12 rue de la République");
        TEXT_EXAMPLES.put("zip", "69002");
        TEXT_EXAMPLES.put("code", "ABC-123");
        TEXT_EXAMPLES.put("status", "ACTIVE");
        TEXT_EXAMPLES.put("currency", "EUR");
    }

    static String docExample(Field f) {
        if (f.ref() != null) return SAMPLE_ID;
        return switch (f.type()) {
            case "String" -> {
                String lower = f.name().toLowerCase();
                yield TEXT_EXAMPLES.entrySet().stream().filter(e -> lower.contains(e.getKey()))
                        .map(Map.Entry::getValue).findFirst().orElse("exemple");
            }
            case "Integer", "Long" -> "42";
            case "Double" -> "4.2";
            case "Boolean" -> "true";
            case "BigDecimal" -> "19.99";
            case "LocalDate" -> "2026-01-31";
            case "Instant" -> "2026-01-31T10:00:00Z";
            default -> SAMPLE_ID;
        };
    }

    /** Échantillons Java où la 1re référence est inconnue. */
    String badRefSamples() {
        Field first = refFields.get(0);
        return join(fields, f -> f == first ? "UUID.randomUUID()" : f.t().javaSample(), ", ");
    }

    /** Arguments de BODY.formatted(...) où la 1re référence est {@code referencedId}. */
    String refsWithFirst() {
        if (refFields.isEmpty()) return "";
        Field first = refFields.get(0);
        return join(refFields, f -> f == first ? "referencedId" : f.ref() + "CrudTest.createOne(this)", ", ");
    }

    Path src(String module, String scope, String relative) {
        return src(root, basePackage, vars.get("pkg"), module, scope, relative);
    }

    static Path src(Path root, String basePackage, String pkg, String module, String scope, String relative) {
        return root.resolve(module).resolve("src").resolve(scope).resolve("java")
                .resolve(basePackage.replace('.', '/')).resolve(pkg).resolve(relative + ".java");
    }

    static <T> String join(List<T> items, Function<T, String> f, String separator) {
        return items.stream().map(f).collect(Collectors.joining(separator));
    }

    /** Horodatage {@code yyyyMMddHHmmss}, strictement supérieur à toute migration existante (deux générations dans la même seconde). */
    static String nextMigrationVersion(Path migrations) throws IOException {
        long version = Long.parseLong(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")));
        if (Files.isDirectory(migrations)) {
            try (Stream<Path> files = Files.list(migrations)) {
                for (Path p : files.toList()) {
                    Matcher m = Pattern.compile("V(\\d+)__.*\\.sql").matcher(p.getFileName().toString());
                    if (m.matches()) version = Math.max(version, Long.parseLong(m.group(1)) + 1);
                }
            }
        }
        return Long.toString(version);
    }

    static String persistence(String model) {
        return decapitalize(model) + "Persistence";
    }

    /** Lit le nom de table dans {@code @Table(name = "…")} d'une entité. */
    static String tableOf(Path entity) throws IOException {
        Matcher m = Pattern.compile("@Table\\(name = \"([^\"]+)\"\\)").matcher(Files.readString(entity));
        if (!m.find()) fail("@Table(name = \"…\") introuvable dans " + entity);
        return m.group(1);
    }

    /** Le package racine est celui de la classe {@code @SpringBootApplication} du launcher. */
    static String basePackage(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root.resolve("launcher/src/main/java"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                if (source.contains("@SpringBootApplication")) {
                    return source.lines().filter(l -> l.startsWith("package ")).findFirst()
                            .map(l -> l.substring("package ".length(), l.indexOf(';')).trim())
                            .orElseThrow();
                }
            }
        }
        fail("Classe @SpringBootApplication introuvable dans launcher/src/main/java.");
        return null;
    }

    /** Pluriel anglais simple. Cas irréguliers : --plural=People. */
    static String plural(String word) {
        if (word.matches(".*[^aeiou]y")) return word.substring(0, word.length() - 1) + "ies";
        if (word.matches(".*(s|x|z|ch|sh)")) return word + "es";
        return word + "s";
    }

    /** {@code BlogPosts} → {@code blog-posts} / {@code blog_posts} ; {@code address2Line} → {@code address2_line}. */
    static String separated(String camel, String separator) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1" + separator + "$2").toLowerCase();
    }

    static String decapitalize(String s) {
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    static void fail(String message) {
        System.err.println(message);
        System.exit(1);
    }
}
