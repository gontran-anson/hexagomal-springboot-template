import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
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
 * Types : String Text Integer Long Double Boolean BigDecimal LocalDate LocalDateTime Instant UUID, Enum=A,B,C, ou le nom
 * d'un modèle déjà généré. Règles après le type : unique, min=N, max=N, email, url (ex. email:String:unique:email).
 * N'écrase jamais rien : si un seul fichier existe déjà, aucun n'est écrit.
 * Documentation : docs/GENERATEUR.md
 */
public class GenerateModule {

    record Type(String importName, String constraint, String javaSample, String jsonSample, String sql) {}

    static final Map<String, Type> TYPES = new LinkedHashMap<>();
    static {
        TYPES.put("String", new Type(null, "NotBlank", "\"example\"", "\"example\"", "VARCHAR(255)"));
        TYPES.put("Text", new Type(null, "NotBlank", "\"example\"", "\"example\"", "${text}"));   // texte long : String côté Java
        TYPES.put("Integer", new Type(null, "NotNull", "42", "42", "${integer}"));
        TYPES.put("Long", new Type(null, "NotNull", "42L", "42", "${bigint}"));
        TYPES.put("Double", new Type(null, "NotNull", "4.2", "4.2", "${double}"));
        TYPES.put("Boolean", new Type(null, "NotNull", "true", "true", "${boolean}"));
        TYPES.put("BigDecimal", new Type("java.math.BigDecimal", "NotNull", "new BigDecimal(\"9.99\")", "9.99", "NUMERIC(38, 2)"));
        TYPES.put("LocalDate", new Type("java.time.LocalDate", "NotNull", "LocalDate.parse(\"2026-01-31\")", "\"2026-01-31\"", "DATE"));
        TYPES.put("LocalDateTime", new Type("java.time.LocalDateTime", "NotNull", "LocalDateTime.parse(\"2026-01-31T10:00:00\")", "\"2026-01-31T10:00:00\"", "${datetime}"));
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
            "yield", "true", "false", "null", "command", "model", "entity", "request", "page", "size", "sort", "include", "version", "createdAt", "updatedAt",
            "createdBy", "updatedBy", "audit");

    /**
     * Règles d'un champ ({@code email:String:unique:max=120:email}). {@code min} / {@code max} : longueur d'un texte,
     * bornes d'un nombre. {@code format} : {@code email} ou {@code url}.
     */
    record Rules(boolean unique, String min, String max, String format) {
        static final Rules NONE = new Rules(false, null, null, null);

        Rules with(String spec, String rule) {
            if (rule.equals("unique")) return new Rules(true, min, max, format);
            if (rule.equals("email") || rule.equals("url")) {
                if (format != null) fail("« " + spec + " » : un seul format (email ou url).");
                return new Rules(unique, min, max, rule);
            }
            if (rule.matches("(min|max)=-?\\d+(\\.\\d+)?")) {
                String value = rule.substring(4);
                return rule.startsWith("min") ? new Rules(unique, value, max, format) : new Rules(unique, min, value, format);
            }
            fail("« " + spec + " » : règle inconnue « " + rule + " » (unique, min=N, max=N, email, url, optional).");
            return this;
        }
    }

    /** Types où {@code unique} a un sens (égalité exacte, assez de valeurs possibles). */
    static final Set<String> UNIQUE_TYPES = Set.of("String", "Integer", "Long", "UUID", "LocalDate", "LocalDateTime", "Instant");

    /**
     * @param type     le type déclaré ({@code String}, {@code Text}, {@code Enum}…) ; {@code java} : son type Java
     *                 ({@code Text} → {@code String}, {@code Enum} → {@code PostStatus})
     * @param ref      le modèle référencé ({@code User}), ou {@code null} pour un champ simple
     * @param optional référence facultative ({@code author:User?}) : colonne NULL permise
     * @param values   les valeurs d'un {@code Enum}
     */
    record Field(String name, String type, String java, String ref, String refTable, boolean optional, List<String> values, Rules rules) {
        Field(String name, String type, String ref, String refTable, boolean optional) {
            this(name, type, type, ref, refTable, optional, List.of(), Rules.NONE);
        }

        Type t() {
            if (ref != null) return REFERENCE;
            if (type.equals("Enum")) {
                int width = Math.max(50, values.stream().mapToInt(String::length).max().orElse(0));
                return new Type("{{BASE}}.{{pkg}}.model." + java, "NotNull", java + "." + values.get(0), "\"" + values.get(0) + "\"",
                        "VARCHAR(" + width + ")");
            }
            Type t = TYPES.get(type);
            return type.equals("String") && rules.max() != null ? new Type(null, t.constraint(), t.javaSample(), t.jsonSample(),
                    "VARCHAR(" + rules.max() + ")") : t;
        }

        boolean searchable() {
            return ref == null && (type.equals("String") || type.equals("Text"));
        }

        String column() {
            return separated(name, "_");
        }

        /** {@code authorId} → {@code author} : le nom de la relation (?include=author). */
        String relation() {
            return name.substring(0, name.length() - 2);
        }

        /** {@code authorId} → {@code Author}. */
        String Relation() {
            return Character.toUpperCase(name.charAt(0)) + name.substring(1, name.length() - 2);
        }
    }

    /** Une règle permise sur ce type, des bornes cohérentes, des exemples possibles (tests générés). */
    static void checkRules(String spec, Field f) {
        Rules r = f.rules();
        String type = f.type();
        boolean text = type.equals("String") || type.equals("Text");
        boolean number = Set.of("Integer", "Long", "BigDecimal", "Double").contains(type);
        if (r.unique() && !UNIQUE_TYPES.contains(type)) fail("« " + spec + " » : unique sur " + String.join(", ", new TreeSet<>(UNIQUE_TYPES)) + " seulement.");
        if (r.format() != null && !type.equals("String")) fail("« " + spec + " » : " + r.format() + " s'applique à un String.");
        if ((r.min() != null || r.max() != null) && !text && !number) fail("« " + spec + " » : min / max sur un texte (longueur) ou un nombre seulement.");
        boolean integer = text || type.equals("Integer") || type.equals("Long");
        for (String bound : java.util.Arrays.asList(r.min(), r.max())) {
            if (bound != null && integer && !bound.matches("-?\\d+")) fail("« " + spec + " » : borne entière attendue (" + bound + ").");
            if (bound != null && text && bound.startsWith("-")) fail("« " + spec + " » : longueur négative.");
        }
        if (r.min() != null && r.max() != null && new java.math.BigDecimal(r.min()).compareTo(new java.math.BigDecimal(r.max())) > 0) {
            fail("« " + spec + " » : min > max.");
        }
        if (type.equals("String") && r.max() != null && Integer.parseInt(r.max()) > 4000) {
            fail("« " + spec + " » : au-delà de 4000 caractères, utiliser Text (texte long).");
        }
        if (text && r.max() != null && Integer.parseInt(r.max()) == 0) fail("« " + spec + " » : max=0 (texte toujours vide).");
        int needed = "email".equals(r.format()) ? (r.unique() ? 25 : 17) : "url".equals(r.format()) ? (r.unique() ? 28 : 19) : 0;
        if (needed > 0 && r.max() != null && Integer.parseInt(r.max()) < needed) {
            fail("« " + spec + " » : max=" + r.max() + " trop court pour un exemple de " + r.format() + " (" + needed + " au moins).");
        }
    }

    /** Annotations de validation des règles ({@code @Size}, {@code @Min}, {@code @Email}…), suivies d'une espace. */
    static String validations(Field f) {
        Rules r = f.rules();
        List<String> out = new ArrayList<>();
        boolean text = f.type().equals("String") || f.type().equals("Text");
        if (text && (r.min() != null || r.max() != null)) {
            out.add("@Size(" + (r.min() != null ? "min = " + r.min() : "") + (r.min() != null && r.max() != null ? ", " : "")
                    + (r.max() != null ? "max = " + r.max() : "") + ")");
        } else if (f.type().equals("Integer") || f.type().equals("Long")) {
            if (r.min() != null) out.add("@Min(" + r.min() + ")");
            if (r.max() != null) out.add("@Max(" + r.max() + ")");
        } else if (f.type().equals("BigDecimal") || f.type().equals("Double")) {
            if (r.min() != null) out.add("@DecimalMin(\"" + r.min() + "\")");
            if (r.max() != null) out.add("@DecimalMax(\"" + r.max() + "\")");
        }
        if ("email".equals(r.format())) out.add("@Email");
        if ("url".equals(r.format())) out.add("@Pattern(regexp = \"https?://\\\\S+\", message = \"must be an http(s) URL\")");
        return out.isEmpty() ? "" : String.join(" ", out) + " ";
    }

    /** Les imports de {@link #validations}. */
    static List<String> validationImports(Field f) {
        String v = validations(f);
        return java.util.stream.Stream.of("Size", "Min", "Max", "DecimalMin", "DecimalMax", "Email", "Pattern")
                .filter(a -> v.contains("@" + a + "(") || v.contains("@" + a + " ")).map(a -> "jakarta.validation.constraints." + a).toList();
    }

    /** Annotations JPA avant {@code @Column} : texte long, énumération (en clair, VARCHAR sur toutes les bases). */
    static String columnAnnotations(Field f) {
        return switch (f.type()) {
            case "Text" -> "    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)\n";
            case "Enum" -> "    @Enumerated(EnumType.STRING)\n    @JdbcTypeCode(SqlTypes.VARCHAR)\n";
            default -> "";
        };
    }

    /** Valeur d'exemple d'un texte, dans ses règles (longueur, format) : « example » si possible. */
    static String sampleText(Field f) {
        Rules r = f.rules();
        String s = "email".equals(r.format()) ? "alice@example.com" : "url".equals(r.format()) ? "https://example.com" : "example";
        if (r.min() != null && s.length() < Integer.parseInt(r.min())) s += "x".repeat(Integer.parseInt(r.min()) - s.length());
        if (r.max() != null && s.length() > Integer.parseInt(r.max())) s = s.substring(0, Integer.parseInt(r.max()));
        return s;
    }

    /** Valeur d'exemple d'un nombre : {@code fallback}, ramenée dans ses bornes. */
    static String sampleNumber(Field f, String fallback) {
        java.math.BigDecimal v = new java.math.BigDecimal(fallback);
        if (f.rules().min() != null && v.compareTo(new java.math.BigDecimal(f.rules().min())) < 0) v = new java.math.BigDecimal(f.rules().min());
        if (f.rules().max() != null && v.compareTo(new java.math.BigDecimal(f.rules().max())) > 0) v = new java.math.BigDecimal(f.rules().max());
        String out = v.toPlainString();
        return f.type().equals("Double") && !out.contains(".") ? out + ".0" : out;
    }

    /** Valeur d'exemple en Java, dans les règles du champ. Unique : une nouvelle à chaque évaluation. */
    static String javaSample(Field f) {
        if (f.ref() != null) return f.t().javaSample();
        if (f.rules().unique()) return uniqueSample(f);
        return switch (f.type()) {
            case "String", "Text" -> "\"" + sampleText(f) + "\"";
            case "Integer" -> sampleNumber(f, "42");
            case "Long" -> sampleNumber(f, "42") + "L";
            case "Double" -> sampleNumber(f, "4.2");
            case "BigDecimal" -> "new BigDecimal(\"" + sampleNumber(f, "9.99") + "\")";
            default -> f.t().javaSample();
        };
    }

    /** Valeur d'exemple en JSON (corps des tests fonctionnels ; un champ unique y est remplacé à chaque appel). */
    static String jsonSample(Field f) {
        if (f.ref() != null) return f.t().jsonSample();
        return switch (f.type()) {
            case "String", "Text" -> "\"" + sampleText(f) + "\"";
            case "Integer", "Long" -> sampleNumber(f, "42");
            case "Double" -> sampleNumber(f, "4.2");
            case "BigDecimal" -> sampleNumber(f, "9.99");
            default -> f.t().jsonSample();
        };
    }

    /** Expression Java d'une valeur unique (tests : plusieurs créations ne se gênent pas), dans les règles du champ. */
    static String uniqueSample(Field f) {
        String random = "java.util.UUID.randomUUID().toString().substring(0, 8)";
        String rnd = "java.util.concurrent.ThreadLocalRandom.current()";
        Rules r = f.rules();
        return switch (f.type()) {
            case "String" -> {
                if ("email".equals(r.format())) yield "\"user-\" + " + random + " + \"@example.com\"";
                if ("url".equals(r.format())) yield "\"https://example.com/\" + " + random;
                int max = r.max() == null ? 16 : Math.min(16, Integer.parseInt(r.max()));
                String value = max == 16 ? "\"example-\" + " + random
                        : "java.util.UUID.randomUUID().toString().replace(\"-\", \"\").substring(0, " + max + ")";
                int min = r.min() == null ? 0 : Integer.parseInt(r.min());
                yield min > max ? value + " + \"" + "x".repeat(min - max) + "\"" : value;
            }
            case "Integer" -> rnd + ".nextInt(" + (r.min() == null ? "1" : r.min()) + ", "
                    + (r.max() == null ? "Integer.MAX_VALUE" : r.max() + " + 1") + ")";
            case "Long" -> rnd + ".nextLong(" + (r.min() == null ? "1L" : r.min() + "L") + ", "
                    + (r.max() == null ? "Long.MAX_VALUE" : r.max() + "L + 1") + ")";
            case "LocalDate" -> "java.time.LocalDate.of(2000, 1, 1).plusDays(" + rnd + ".nextInt(1_000_000))";
            case "LocalDateTime" -> "java.time.LocalDateTime.of(2000, 1, 1, 0, 0).plusSeconds(" + rnd + ".nextLong(1_000_000_000L))";
            case "Instant" -> "java.time.Instant.parse(\"2000-01-01T00:00:00Z\").plusSeconds(" + rnd + ".nextLong(1_000_000_000L))";
            default -> "java.util.UUID.randomUUID()";
        };
    }

    static final String USAGE = """
            Usage : java scripts/GenerateModule.java <Modèle> <champ:Type>... [--plural=<Pluriel>] [--access=roles|authenticated|public]
                    java scripts/GenerateModule.java --remove <Modèle> [--yes]
              ex.   java scripts/GenerateModule.java User firstName:String email:String age:Integer
                    java scripts/GenerateModule.java Post title:String:max=120 status:Enum=DRAFT,PUBLISHED author:User
            Types : %s, Enum=A,B,C, ou le nom d'un modèle déjà généré (référence)
            Règles : nom:Type:règle… — unique, min=N, max=N (longueur d'un texte, bornes d'un nombre), email, url""".formatted(String.join(" ", TYPES.keySet()));

    public static void main(String[] args) throws IOException {
        if (args.length == 1 && args[0].equals("--protect")) {
            Path root = Path.of("").toAbsolutePath();
            protect(root, basePackage(root));
            return;
        }
        if (args.length > 0 && args[0].equals("--relation")) {
            Path root = Path.of("").toAbsolutePath();
            relation(root, basePackage(root), List.of(args).subList(1, args.length));
            return;
        }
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
            if (parts.length < 2) fail("Champ invalide « " + spec + " » : forme attendue nom:Type.\n" + USAGE);
            String name = parts[0], type = parts[1];
            if (!name.matches("[a-z][A-Za-z0-9]*")) fail("Nom de champ invalide « " + name + " » : camelCase attendu.");

            Field field;
            // Référence facultative : author:User:optional (ou "author:User?", entre guillemets sous zsh).
            boolean optional = type.endsWith("?");
            if (optional) type = type.substring(0, type.length() - 1);
            Rules rules = Rules.NONE;
            for (String rule : List.of(parts).subList(2, parts.length)) {
                if (rule.equals("optional")) optional = true;
                else rules = rules.with(spec, rule);
            }
            List<String> values = List.of();
            if (type.startsWith("Enum=")) {
                values = List.of(type.substring("Enum=".length()).split(","));
                if (!values.stream().allMatch(v -> v.matches("[A-Z][A-Z0-9_]*")) || new HashSet<>(values).size() != values.size()) {
                    fail("« " + spec + " » : valeurs en MAJUSCULES, distinctes, séparées par des virgules (status:Enum=DRAFT,PUBLISHED).");
                }
                type = "Enum";
            }
            if ((TYPES.containsKey(type) || type.equals("Enum")) && !optional) {
                String java = type.equals("Text") ? "String" : type.equals("Enum") ? model + capitalize(name) : type;
                field = new Field(name, type, java, null, null, false, values, rules);
                checkRules(spec, field);
            } else if (type.matches("[A-Z][A-Za-z0-9]*") && !TYPES.containsKey(type) && !type.equals("Enum")) {
                if (rules != Rules.NONE) fail("« " + spec + " » : pas de règle sur une référence (seulement :optional).");
                String refTable;
                if (type.equals(model)) {
                    // Auto-référence (parent:Category?) : obligatoire, la 1re ligne ne pourrait jamais être créée.
                    if (!optional) fail("Auto-référence « " + spec + " » : forcément facultative, écrire " + spec + ":optional");
                    refTable = separated(plural != null ? plural : plural(model), "_");
                } else {
                    Path refEntity = src(root, base, type.toLowerCase(), "infrastructure", "main", "adapter/" + type + "Entity");
                    if (!Files.exists(refEntity)) {
                        fail("Référence « " + spec + " » : le modèle " + type + " n'existe pas (générez-le d'abord).\n" + USAGE);
                    }
                    refTable = tableOf(refEntity);
                }
                // author:User → champ authorId ; authorId:User aussi.
                String refName = (name.endsWith("Id") ? name.substring(0, name.length() - 2) : name) + "Id";
                field = new Field(refName, "UUID", type, refTable, optional);
            } else if (optional) {
                fail("« " + spec + " » : seule une référence peut être facultative (author:User:optional).");
                return;
            } else {
                fail("Type inconnu « " + type + " ».\n" + USAGE);
                return;
            }
            if (RESERVED.contains(field.name())) fail("Nom de champ réservé : « " + field.name() + " ».");
            if (fields.stream().anyMatch(f -> f.name().equals(field.name()))) fail("Champ en double : « " + field.name() + " ».");
            fields.add(field);
        }

        // Noms de classes uniques dans toute l'API (beans Spring, DTO : ADR-0003) — ex. Profile avec l'outil auth.
        try (Stream<Path> walk = Files.walk(root.resolve("application/src/main/java"))) {
            List<String> taken = walk.filter(p -> Set.of(model + "Controller.java", model + "Response.java", model + "Request.java")
                    .contains(p.getFileName().toString())).map(p -> root.relativize(p).toString()).toList();
            if (!taken.isEmpty()) fail("Le nom « " + model + " » est déjà pris : " + String.join(", ", taken) + " — choisir un autre nom.");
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
        // Modèles référencés, hors auto-référence (qui passe par la persistance du modèle lui-même).
        this.refModels = refFields.stream().map(Field::ref).filter(r -> !r.equals(model)).distinct().toList();

        vars.put("BASE", basePackage);
        vars.put("M", model);
        vars.put("Ms", plural);
        vars.put("ms", decapitalize(plural));
        vars.put("pkg", model.toLowerCase());
        vars.put("path", separated(plural, "-"));
        vars.put("table", separated(plural, "_"));
        vars.put("params", join(fields, f -> f.java() + " " + f.name(), ", "));
        // En-tête des records de premier niveau : un champ par ligne au-delà de 3 champs.
        String wrap = fields.size() > 3 ? ",\n        " : ", ";
        String open = fields.size() > 3 ? "\n        " : "";
        vars.put("recordParams", open + join(fields, f -> f.java() + " " + f.name(), wrap));
        vars.put("versionParam", wrap + "Long version");
        vars.put("auditParam", wrap + "Audit audit");
        vars.put("auditFields", wrap + "Instant createdAt" + wrap + "String createdBy" + wrap + "Instant updatedAt" + wrap + "String updatedBy");
        vars.put("validatedParams", open + join(fields, f -> (f.optional() ? "" : "@" + f.t().constraint() + " ") + validations(f) + f.java() + " " + f.name(), wrap));
        vars.put("args", join(fields, Field::name, ", "));
        vars.put("commandArgs", join(fields, f -> "command." + f.name() + "()", ", "));
        vars.put("modelArgs", join(fields, f -> "model." + f.name() + "()", ", "));
        vars.put("requireNonNull", join(fields.stream().filter(f -> !f.optional()).toList(),
                f -> "        Objects.requireNonNull(" + f.name() + ", \"" + f.name() + "\");", "\n"));
        vars.put("entityFields", join(fields, f -> columnAnnotations(f) + "    @Column(name = \"" + f.column() + "\"" + (f.optional() ? "" : ", nullable = false")
                + (f.type().equals("Text") ? ", length = Integer.MAX_VALUE" : f.rules().max() != null && f.type().equals("String") ? ", length = " + f.rules().max() : "")
                + ")\n    private " + f.java() + " " + f.name() + ";", "\n\n"));
        vars.put("entityAssign", join(fields, f -> "        this." + f.name() + " = " + f.name() + ";", "\n"));
        vars.put("javaSamples", join(fields, f -> f.optional() ? "null" : javaSample(f), ", "));
        vars.put("jsonBody", "{" + join(fields, f -> "\"" + f.name() + "\": " + (f.optional() ? "null" : jsonSample(f)), ", ") + "}");
        vars.put("fieldNames", join(fields, f -> "\"" + f.name() + "\"", ", "));
        vars.put("firstField", fields.get(0).name());

        // --- Unicité (règle unique) ------------------------------------------------------------------
        List<Field> uniques = fields.stream().filter(f -> f.rules().unique()).toList();
        for (String key : List.of("uniqueCreate", "uniqueUpdate")) {
            String id = key.equals("uniqueCreate") ? "null" : "id";
            vars.put(key, join(uniques, f -> "        if (taken(\"" + f.name() + "\", command." + f.name() + "(), " + id
                    + ")) throw new ConflictException(\"" + f.name() + " already used: \" + command." + f.name() + "());\n", ""));
        }
        vars.put("taken", uniques.isEmpty() ? "" : """

                    /** Unicité : un autre {{M}} (non supprimé) a déjà cette valeur. */
                    // ponytail: lire puis écrire n'est pas atomique : deux créations simultanées peuvent passer. Index unique
                    // partiel (WHERE "deleted_at" IS NULL) en migration sur PostgreSQL / SQL Server / SQLite si ça compte.
                    private boolean taken(String field, Object value, UUID id) {
                        return {{ms}}.findAll(PageQuery.of(0, 2).in(field, List.of(value))).items().stream().anyMatch(m -> !m.id().equals(id));
                    }
                """.replace("{{M}}", model).replace("{{ms}}", vars.get("ms")));

        // --- Références vers d'autres modèles -------------------------------------------------------
        vars.put("m", decapitalize(model));
        vars.put("refCtorParams", join(refModels, r -> ", " + r + "PersistencePort " + persistence(r), ""));
        vars.put("refCtorFields", join(refModels, r -> "    private final " + r + "PersistencePort " + persistence(r) + ";\n", ""));
        vars.put("refCtorAssign", join(refModels, r -> "\n        this." + persistence(r) + " = " + persistence(r) + ";", ""));
        vars.put("refArgs", join(refModels, r -> ", " + persistence(r), ""));
        vars.put("refFakeArgs", join(refModels, r -> ", new InMemory" + r + "Persistence().knowing(KNOWN_REFERENCE)", ""));
        vars.put("refChecks", join(refFields, f -> "        if (" + (f.optional() ? "command." + f.name() + "() != null && " : "")
                + "!" + persistenceOf(f) + ".existsById(command." + f.name() + "())) {\n"
                + "            throw new BusinessRuleException(\"" + f.ref() + " \" + command." + f.name() + "() + \" does not exist\");\n"
                + "        }\n", ""));
        // Auto-référence : un élément ne peut pas être son propre parent.
        vars.put("selfChecks", join(refFields.stream().filter(f -> f.ref().equals(model)).toList(),
                f -> "        if (id.equals(command." + f.name() + "())) throw new BusinessRuleException(\"" + model
                        + " cannot reference itself\");\n", ""));
        // --- Accès (outil auth) ----------------------------------------------------------------------
        String role = separated(model, "-");
        for (String action : List.of("read", "create", "update", "delete")) {
            String key = "pre" + Character.toUpperCase(action.charAt(0)) + action.substring(1);
            vars.put(key, "roles".equals(access) ? "@PreAuthorize(\"hasAuthority('" + role + ":" + action + "')\")\n    " : "");
        }
        vars.put("role", role);
        vars.put("includeDoc", includeDoc(refFields.stream().map(Field::relation).toList()));
        listVars();
        vars.put("bodyArgs", requiredRefs().isEmpty() ? "" : ".formatted(" + join(requiredRefs(), f -> f.ref() + "CrudTest.createOne(api)", ", ") + ")");
        vars.put("bodyReturn", bodyReturn());
    }

    /** Filtre « égal à l'une des valeurs » : types à égalité exacte. */
    static final Set<String> IN_TYPES = Set.of("String", "Boolean", "UUID", "Integer", "Long", "LocalDate", "Enum");
    /** Filtre par bornes (…From, …To) : types ordonnés. */
    static final Set<String> RANGE_TYPES = Set.of("Integer", "Long", "BigDecimal", "Double", "LocalDate", "LocalDateTime", "Instant");

    /** La liste : ?sort=, un filtre par champ (égalité ou bornes), et createdAtFrom / createdAtTo. */
    void listVars() {
        List<String> params = new ArrayList<>(List.of("@RequestParam(defaultValue = \"0\") int page",
                "@RequestParam(defaultValue = \"20\") int size", "@RequestParam(required = false) String sort"));
        List<String> docs = new ArrayList<>();
        StringBuilder query = new StringBuilder("PageQuery.of(page, size).sortedBy(Sorting.parse(sort, SORTABLE))");
        List<String[]> filters = new ArrayList<>();   // {nom Java, type, exemple, type Java}
        for (Field f : fields) {
            String type = f.ref() != null ? "UUID" : f.type();
            String example = f.ref() != null ? "3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10" : jsonSample(f).replace("\"", "");
            filters.add(new String[]{f.name(), type, example, f.java()});
        }
        filters.add(new String[]{"createdAt", "Instant", "2026-01-31T10:00:00Z", "Instant"});
        Set<String> names = new HashSet<>(List.of("page", "size", "sort", "include"));
        for (String[] f : filters) {
            String name = f[0], type = f[1], example = f[2], java = f[3];
            String format = type.equals("LocalDate") ? "@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) "
                    : type.equals("Instant") || type.equals("LocalDateTime") ? "@DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) " : "";
            if (IN_TYPES.contains(type)) {
                params.add("@RequestParam(required = false) " + format + "List<" + java + "> " + name);
                docs.add("@param " + name + " filtre : {@code " + name + "} vaut l'une de ces valeurs (séparées par des virgules). Ex. {@code " + example + "}");
                query.append("\n                .in(\"").append(name).append("\", ").append(name).append(")");
                if (!names.add(name)) fail("Champ « " + name + " » : nom réservé à la liste.");
            }
            if (RANGE_TYPES.contains(type)) {
                params.add("@RequestParam(required = false) " + format + java + " " + name + "From");
                params.add("@RequestParam(required = false) " + format + java + " " + name + "To");
                docs.add("@param " + name + "From filtre : {@code " + name + "} supérieur ou égal à. Ex. {@code " + example + "}");
                docs.add("@param " + name + "To filtre : {@code " + name + "} inférieur ou égal à. Ex. {@code " + example + "}");
                query.append("\n                .between(\"").append(name).append("\", ").append(name).append("From, ").append(name).append("To)");
                for (String n : List.of(name + "From", name + "To")) {
                    if (!names.add(n)) fail("Champ « " + n + " » : déjà pris par le filtre de liste de « " + name + " » (renommez-le).");
                }
            }
        }
        List<String> texts = fields.stream().filter(Field::searchable).map(Field::name).toList();
        if (!texts.isEmpty()) {
            if (!names.add("q")) fail("Champ « q » : nom réservé à la recherche de la liste (renommez-le).");
            params.add("@RequestParam(required = false) String q");
            docs.add("@param q recherche dans " + String.join(", ", texts) + ", sans tenir compte de la casse : texte contenu, ou début"
                    + " de mots quand la recherche plein texte est active. Ex. {@code exam}");
            query.append("\n                .search(q, ").append(join(texts, n -> "\"" + n + "\"", ", ")).append(")");
        }
        params.add("@RequestParam(required = false) String include");
        // Un texte long ne se trie pas (CLOB : refusé par Oracle).
        List<String> sortable = new ArrayList<>(fields.stream().filter(f -> !f.type().equals("Text")).map(Field::name).toList());
        sortable.addAll(List.of("createdAt", "updatedAt"));
        vars.put("listParams", String.join(",\n            ", params));
        vars.put("listDoc", String.join("\n     * ", docs));
        vars.put("listQuery", query.toString());
        vars.put("sortable", join(sortable, n -> "\"" + n + "\"", ", "));
        vars.put("sortDoc", String.join(", ", sortable));
        // Test fonctionnel : filtre sur le premier champ à égalité (hors référence), avec sa valeur d'exemple.
        // « example » : début de la valeur d'exemple d'un texte (les uniques aussi, sauf très courts).
        // Début de mot : vrai pour LIKE comme pour l'index plein texte (./hexa search:index).
        vars.put("searchParam", fields.stream().filter(f -> f.searchable() && f.rules().format() == null).anyMatch(f -> (f.rules().unique()
                ? uniqueSample(f) : "\"" + sampleText(f)).startsWith("\"examp")) ? "&q=EXAMP" : "");
        vars.put("filterParam", fields.stream().filter(f -> f.ref() == null && IN_TYPES.contains(f.type()) && !f.rules().unique()).findFirst()
                .map(f -> "&" + f.name() + "=" + jsonSample(f).replace("\"", "")).orElse(""));
    }

    void run() throws IOException {
        Map<Path, String> files = new LinkedHashMap<>();
        String M = model;

        files.put(src("domain", "main", "model/" + M), model());
        for (Field f : fields) if (f.type().equals("Enum")) files.put(src("domain", "main", "model/" + f.java()), enumType(f));
        files.put(src("domain", "main", "port/api/" + M + "ServicePort"), servicePort());
        files.put(src("domain", "main", "port/spi/" + M + "PersistencePort"), persistencePort());
        files.put(src("domain", "main", "service/" + M + "Service"), service());
        files.put(src("domain", "test", "service/" + M + "ServiceTest"), serviceTest());
        files.put(src("domain", "test", "fake/InMemory" + M + "Persistence"), fake());

        files.put(src("infrastructure", "main", "adapter/" + M + "Entity"), entity());
        files.put(src("infrastructure", "main", "adapter/" + M + "SpringDataRepository"), springDataRepository());
        files.put(src("infrastructure", "main", "adapter/" + M + "JpaAdapter"), jpaAdapter());

        files.put(src("application", "main", "controller/" + M + "Request"), request());
        files.put(src("application", "main", "controller/" + M + "Response"), response());
        files.put(src("application", "main", "controller/" + M + "Controller"), controller());
        files.put(src("application", "main", "controller/" + M + "Includes"), includes());
        for (Field f : refFields) files.put(src("application", "main", "controller/" + M + f.Relation() + "Relation"), belongsTo(f));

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
            Files.writeString(file.getKey(), file.getValue().replaceAll("(?m)[ \\t]+$", ""));   // hygiène (Spotless)
            System.out.println("  + " + root.relativize(file.getKey()));
        }
        if ("public".equals(access)) addPublicPaths();

        String path = "/" + vars.get("path");
        System.out.println("""

                Module %s généré (%d fichiers). Endpoints (%sController) :
                  POST   %s                      créer      → 201
                  GET    %s?sort=-createdAt      lister     → 200 (page, tri, filtres : voir /docs)
                  GET    %s/{id}                 lire       → 200 | 404
                  PUT    %s/{id}                 remplacer  → 200 | 404 | 409
                  PATCH  %s/{id}                 modifier   → 200 | 404 | 409 (seuls les champs envoyés)
                  DELETE %s/{id}                 supprimer  → 204 | 404 (suppression logique)

                Ensuite : ./hexa test   (puis ajoutez vos règles métier dans %sService.java)"""
                .formatted(M, files.size(), M, path, path, path, path, path, path, M));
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
                 *
                 * {@code version} : {@code null} tant qu'il n'est pas enregistré, puis augmentée à chaque modification ;
                 * enregistrer une version périmée → {@code ConflictException} (verrouillage optimiste).
                 * {@code audit} : qui l'a créé et modifié, et quand (rempli par la base ; {@code null} → {@link Audit#NONE}).
                 */
                public record {{M}}(UUID id, {{recordParams}}{{versionParam}}{{auditParam}}) {

                    public {{M}} {
                        Objects.requireNonNull(id, "id");
                        audit = audit == null ? Audit.NONE : audit;
                {{requireNonNull}}
                    }
                }
                """, imports(true, "java.util.Objects", "java.util.UUID", "{{BASE}}.common.model.Audit"));
    }

    /** Les valeurs d'un champ {@code Enum} : un type du domaine, enregistré en clair (VARCHAR). */
    String enumType(Field f) {
        return render("""
                package {{BASE}}.{{pkg}}.model;

                /** Valeurs de {@code {{M}}.%s} (généré). En ajouter une : ici ; la colonne est un VARCHAR (pas de migration). */
                public enum %s {
                    %s
                }
                """.formatted(f.name(), f.java(), String.join(", ", f.values())), "");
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

                    /**
                     * Remplacement complet. Inconnu → 404 ; référence inconnue → 422 ; {@code version} (attendue,
                     * {@code null} : pas de contrôle) différente de l'actuelle, ou modification concurrente → 409.
                     */
                    {{M}} update(UUID id, Command command, Long version);

                    /** Inconnu → 404. Règles des relations (cascade, refus → 409) appliquées d'abord. */
                    void delete(UUID id);

                    /** Plusieurs {{M}} par identifiant (inconnus et supprimés ignorés) : pour charger une relation en lot. */
                    List<{{M}}> getAll(Collection<UUID> ids);
                {{listByPorts}}}
                """.replace("{{listByPorts}}", join(refFields, f -> """

                    // relation: %1$s → %2$s
                    /** Les {{Ms}} de ces %2$s, en lot (preload de la relation inverse). */
                    List<{{M}}> listBy%3$s(Collection<UUID> %1$ss);

                    /** Les {{Ms}} de ces %2$s, page par page (sous-ressource). */
                    Page<{{M}}> listBy%3$s(Collection<UUID> %1$ss, PageQuery query);
                """.formatted(f.name(), f.ref(), f.Relation()), "")), imports(true, "{{BASE}}.common.model.Page", "{{BASE}}.common.model.PageQuery",
                "{{BASE}}.{{pkg}}.model.{{M}}", "java.util.Collection", "java.util.List", "java.util.UUID"));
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
                {{finders}}}
                """.replace("{{finders}}", join(refFields, f -> """

                    List<{{M}}> findAllBy%1$sIn(Collection<UUID> %2$ss);

                    Page<{{M}}> findBy%1$sIn(Collection<UUID> %2$ss, PageQuery query);
                """.formatted(capitalize(f.name()), f.name()), "")),
                imports(false, refFields.isEmpty()
                        ? new String[]{"{{BASE}}.common.port.spi.CrudPersistencePort", "{{BASE}}.{{pkg}}.model.{{M}}", "java.util.UUID"}
                        : new String[]{"{{BASE}}.common.port.spi.CrudPersistencePort", "{{BASE}}.{{pkg}}.model.{{M}}", "java.util.UUID",
                        "{{BASE}}.common.model.Page", "{{BASE}}.common.model.PageQuery", "java.util.Collection", "java.util.List"}));
    }

    String service() {
        return render("""
                package {{BASE}}.{{pkg}}.service;

                %s
                /** Logique métier des {{M}} (généré) : implémente le port API, s'appuie sur les ports SPI. */
                public final class {{M}}Service implements {{M}}ServicePort {

                    private final {{M}}PersistencePort {{ms}};
                    private final DeletionRulesPort deletions;
                {{refCtorFields}}
                    public {{M}}Service({{M}}PersistencePort {{ms}}, DeletionRulesPort deletions{{refCtorParams}}) {
                        this.{{ms}} = {{ms}};
                        this.deletions = deletions;{{refCtorAssign}}
                    }

                    @Override
                    public {{M}} create(Command command) {
                {{refChecks}}{{uniqueCreate}}        return {{ms}}.save(new {{M}}(Uuids.v7(), {{commandArgs}}, null, null));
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
                    public {{M}} update(UUID id, Command command, Long version) {
                        {{M}} current = get(id);
                        if (version != null && !version.equals(current.version())) {
                            throw new ConflictException("{{M}} " + id + " has changed: version " + current.version() + ", not " + version);
                        }
                {{selfChecks}}{{refChecks}}{{uniqueUpdate}}        return {{ms}}.save(new {{M}}(id, {{commandArgs}}, current.version(), current.audit()));
                    }

                    @Override
                    public void delete(UUID id) {
                        if (!{{ms}}.existsById(id)) throw new NotFoundException("{{M}}", id);
                        deletions.delete("{{M}}", id, () -> {{ms}}.deleteById(id));
                    }

                    @Override
                    public List<{{M}}> getAll(Collection<UUID> ids) {
                        return {{ms}}.findAllByIds(ids);
                    }
                {{taken}}{{listBy}}}
                """.replace("{{listBy}}", join(refFields, f -> """

                    @Override
                    public List<{{M}}> listBy%1$s(Collection<UUID> %2$ss) {
                        return %2$ss.isEmpty() ? List.of() : {{ms}}.findAllBy%3$sIn(%2$ss);
                    }

                    @Override
                    public Page<{{M}}> listBy%1$s(Collection<UUID> %2$ss, PageQuery query) {
                        return %2$ss.isEmpty() ? new Page<>(List.of(), query.page(), query.size(), 0) : {{ms}}.findBy%3$sIn(%2$ss, query);
                    }
                """.formatted(f.Relation(), f.name(), capitalize(f.name())), "")),
                imports(false, withRefs("{{BASE}}.common.exception.NotFoundException", "{{BASE}}.common.exception.ConflictException",
                "{{BASE}}.common.model.Page",
                "{{BASE}}.common.model.PageQuery", "{{BASE}}.{{pkg}}.model.{{M}}", "{{BASE}}.{{pkg}}.port.api.{{M}}ServicePort",
                "{{BASE}}.{{pkg}}.port.spi.{{M}}PersistencePort", "{{BASE}}.common.port.spi.DeletionRulesPort",
                "{{BASE}}.common.model.Uuids", "java.util.Collection", "java.util.List", "java.util.UUID")));
    }

    /** Fausse persistance de {{M}}, réutilisée par les tests des modules qui le référencent. */
    String fake() {
        return render("""
                package {{BASE}}.{{pkg}}.fake;

                %s
                /** Persistance de {{M}} en mémoire pour les tests unitaires (générée) ; {@code knowing(id)} : une référence valide. */
                public class InMemory{{M}}Persistence extends InMemoryCrudPersistence<{{M}}, UUID> implements {{M}}PersistencePort {

                    public InMemory{{M}}Persistence() {
                        super({{M}}::id);
                    }

                    @Override
                    public InMemory{{M}}Persistence knowing(UUID id) {
                        super.knowing(id);
                        return this;
                    }

                    /** Comme la base : version périmée → 409 ; version augmentée à chaque enregistrement. */
                    @Override
                    public {{M}} save({{M}} model) {
                        Long current = findById(model.id()).map({{M}}::version).orElse(null);
                        if (model.version() != null && !model.version().equals(current)) {
                            throw new ConflictException("{{M}} " + model.id() + " has changed");
                        }
                        return super.save(new {{M}}(model.id(), {{modelArgs}}, model.version() == null ? 0L : model.version() + 1, model.audit()));
                    }
                {{fakeFinders}}}
                """.replace("{{fakeFinders}}", join(refFields, f -> """

                    @Override
                    public List<{{M}}> findAllBy%1$sIn(Collection<UUID> %2$ss) {
                        return stored().stream().filter(m -> %2$ss.contains(m.%2$s())).toList();
                    }

                    @Override
                    public Page<{{M}}> findBy%1$sIn(Collection<UUID> %2$ss, PageQuery query) {
                        return page(findAllBy%1$sIn(%2$ss), query);
                    }
                """.formatted(capitalize(f.name()), f.name()), "")), imports(false, refFields.isEmpty()
                ? new String[]{"{{BASE}}.common.fake.InMemoryCrudPersistence", "{{BASE}}.{{pkg}}.model.{{M}}",
                "{{BASE}}.{{pkg}}.port.spi.{{M}}PersistencePort", "java.util.UUID", "{{BASE}}.common.exception.ConflictException"}
                : new String[]{"{{BASE}}.common.fake.InMemoryCrudPersistence", "{{BASE}}.{{pkg}}.model.{{M}}",
                "{{BASE}}.common.exception.ConflictException",
                "{{BASE}}.{{pkg}}.port.spi.{{M}}PersistencePort", "java.util.UUID", "{{BASE}}.common.model.Page",
                "{{BASE}}.common.model.PageQuery", "java.util.Collection", "java.util.List"}));
    }

    String serviceTest() {
        String refTest = refFields.isEmpty() ? "" : """

                    @Test
                    void an_unknown_reference_is_refused() {
                        assertThatThrownBy(() -> service.create(new Command({{badRefSamples}})))
                                .isInstanceOf(BusinessRuleException.class)
                                .hasMessageContaining("{{firstRef}}");
                    }
                """.replace("{{badRefSamples}}", badRefSamples()).replace("{{firstRef}}", refFields.get(0).ref());
        String listByTests = join(refFields, f -> """

                    @Test
                    void list_by_%1$s_returns_its_{{ms}}() {
                        {{M}} created = {{ms}}.save(new {{M}}(UUID.randomUUID(), %3$s, null, null));

                        assertThat(service.listBy%2$s(List.of(KNOWN_REFERENCE))).containsExactly(created);
                        assertThat(service.listBy%2$s(List.of(KNOWN_REFERENCE), PageQuery.of(0, 10)).items()).containsExactly(created);
                        assertThat(service.listBy%2$s(List.of())).isEmpty();
                    }
                """.formatted(separated(f.relation(), "_"), f.Relation(),
                join(fields, g -> g == f ? "KNOWN_REFERENCE" : g.optional() ? "null" : javaSample(g), ", ")), "");
        List<String> extra = new ArrayList<>(List.of("{{BASE}}.common.exception.NotFoundException", "{{BASE}}.common.model.Page",
                "{{BASE}}.common.exception.ConflictException",
                "{{BASE}}.common.model.PageQuery", "{{BASE}}.{{pkg}}.model.{{M}}", "{{BASE}}.{{pkg}}.fake.InMemory{{M}}Persistence",
                "{{BASE}}.{{pkg}}.port.api.{{M}}ServicePort.Command", "org.junit.jupiter.api.Test", "java.util.UUID"));
        for (String r : refModels) extra.add("{{BASE}}." + r.toLowerCase() + ".fake.InMemory" + r + "Persistence");
        if (!refFields.isEmpty()) {
            extra.add("{{BASE}}.common.exception.BusinessRuleException");
            extra.add("java.util.List");
        }
        // Auto-référence : KNOWN_REFERENCE doit exister dans la persistance du modèle lui-même.
        vars.put("self", refFields.stream().anyMatch(f -> f.ref().equals(model)) ? ".knowing(KNOWN_REFERENCE)" : "");

        return render("""
                package {{BASE}}.{{pkg}}.service;

                %s
                import static org.assertj.core.api.Assertions.assertThat;
                import static org.assertj.core.api.Assertions.assertThatThrownBy;

                /** Tests unitaires de {{M}}Service (générés) : sans Spring, avec une persistance en mémoire (pas de mock). */
                class {{M}}ServiceTest {

                    static final UUID KNOWN_REFERENCE = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

                    private final InMemory{{M}}Persistence {{ms}} = new InMemory{{M}}Persistence(){{self}};
                    private final {{M}}Service service = new {{M}}Service({{ms}}, (model, id, deletion) -> deletion.run(){{refFakeArgs}});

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
                    void get_all_ignores_unknown_ids() {
                        {{M}} created = create();

                        assertThat(service.getAll(java.util.List.of(created.id(), UUID.randomUUID()))).containsExactly(created);
                    }

                    @Test
                    void update_replaces_the_data_and_keeps_the_id() {
                        {{M}} created = create();

                        {{M}} updated = service.update(created.id(), new Command({{javaSamples}}), created.version());

                        assertThat(updated.id()).isEqualTo(created.id());
                        assertThat(updated.version()).isEqualTo(created.version() + 1);
                        assertThat({{ms}}.findAll(PageQuery.of(0, 10)).totalElements()).isEqualTo(1);
                    }

                    @Test
                    void update_of_an_unknown_id_is_not_found() {
                        assertThatThrownBy(() -> service.update(UUID.randomUUID(), new Command({{javaSamples}}), null))
                                .isInstanceOf(NotFoundException.class);
                    }

                    @Test
                    void update_of_a_stale_version_is_a_conflict() {
                        {{M}} created = create();
                        service.update(created.id(), new Command({{javaSamples}}), created.version());

                        assertThatThrownBy(() -> service.update(created.id(), new Command({{javaSamples}}), created.version()))
                                .isInstanceOf(ConflictException.class);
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
                """ + refTest + listByTests + """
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

                    /** Verrouillage optimiste : {@code null} → insertion ; sinon UPDATE … WHERE version = ?, périmée → 409. */
                    @Version
                    @Column(name = "version", nullable = false)
                    private Long version;

                    protected {{M}}Entity() {
                        // requis par JPA
                    }

                    private {{M}}Entity(UUID id, {{params}}, Long version) {
                        this.id = id;
                {{entityAssign}}
                        this.version = version;
                    }

                    static {{M}}Entity from({{M}} model) {
                        return new {{M}}Entity(model.id(), {{modelArgs}}, model.version()).keeping(model.audit());
                    }

                    {{M}} toModel() {
                        return new {{M}}(id, {{args}}, version, audit());
                    }
                }
                """, imports(true, entityImports()));
    }

    String[] entityImports() {
        List<String> all = new ArrayList<>(List.of("{{BASE}}.common.adapter.persistence.AuditableEntity", "{{BASE}}.{{pkg}}.model.{{M}}",
                "jakarta.persistence.Column", "jakarta.persistence.Entity", "jakarta.persistence.Id",
                "jakarta.persistence.Table", "jakarta.persistence.Version", "java.util.UUID"));
        if (fields.stream().anyMatch(f -> f.type().equals("Text") || f.type().equals("Enum"))) {
            all.addAll(List.of("org.hibernate.annotations.JdbcTypeCode", "org.hibernate.type.SqlTypes"));
        }
        if (fields.stream().anyMatch(f -> f.type().equals("Enum"))) all.addAll(List.of("jakarta.persistence.EnumType", "jakarta.persistence.Enumerated"));
        return all.toArray(String[]::new);
    }

    String springDataRepository() {
        return render("""
                package {{BASE}}.{{pkg}}.adapter;

                %s
                /** Repository Spring Data (généré). Détail technique de l'adaptateur : invisible du domaine. */
                interface {{M}}SpringDataRepository extends JpaRepository<{{M}}Entity, UUID>, JpaSpecificationExecutor<{{M}}Entity> {
                {{repoFinders}}}
                """.replace("{{repoFinders}}", join(refFields, f -> """

                    List<{{M}}Entity> findAllBy%1$sIn(Collection<UUID> %2$ss);

                    Page<{{M}}Entity> findBy%1$sIn(Collection<UUID> %2$ss, Pageable pageable);
                """.formatted(capitalize(f.name()), f.name()), "")), imports(false, refFields.isEmpty()
                ? new String[]{"org.springframework.data.jpa.repository.JpaRepository",
                "org.springframework.data.jpa.repository.JpaSpecificationExecutor", "java.util.UUID"}
                : new String[]{"org.springframework.data.jpa.repository.JpaRepository",
                "org.springframework.data.jpa.repository.JpaSpecificationExecutor", "java.util.UUID",
                "org.springframework.data.domain.Page", "org.springframework.data.domain.Pageable",
                "java.util.Collection", "java.util.List"}));
    }

    String jpaAdapter() {
        return render("""
                package {{BASE}}.{{pkg}}.adapter;

                %s
                /** Adaptateur : implémente le port SPI {@link {{M}}PersistencePort} avec JPA (généré). Requêtes spécifiques : ici. */
                @Repository
                class {{M}}JpaAdapter extends JpaCrudAdapter<{{M}}, {{M}}Entity, UUID> implements {{M}}PersistencePort {

                    private final {{M}}SpringDataRepository repository;

                    {{M}}JpaAdapter({{M}}SpringDataRepository repository) {
                        super(repository);
                        this.repository = repository;
                    }

                    @Override
                    protected {{M}}Entity toEntity({{M}} model) {
                        return {{M}}Entity.from(model);
                    }

                    @Override
                    protected {{M}} toModel({{M}}Entity entity) {
                        return entity.toModel();
                    }
                {{adapterFinders}}}
                """.replace("{{adapterFinders}}", join(refFields, f -> """

                    @Override
                    public List<{{M}}> findAllBy%1$sIn(Collection<UUID> %2$ss) {
                        return repository.findAllBy%1$sIn(%2$ss).stream().map(this::toModel).toList();
                    }

                    @Override
                    public Page<{{M}}> findBy%1$sIn(Collection<UUID> %2$ss, PageQuery query) {
                        return page(query, p -> repository.findBy%1$sIn(%2$ss, p));
                    }
                """.formatted(capitalize(f.name()), f.name()), "")), imports(false, refFields.isEmpty()
                ? new String[]{"{{BASE}}.common.adapter.persistence.JpaCrudAdapter", "{{BASE}}.{{pkg}}.model.{{M}}",
                "{{BASE}}.{{pkg}}.port.spi.{{M}}PersistencePort", "org.springframework.stereotype.Repository", "java.util.UUID"}
                : new String[]{"{{BASE}}.common.adapter.persistence.JpaCrudAdapter", "{{BASE}}.{{pkg}}.model.{{M}}",
                "{{BASE}}.{{pkg}}.port.spi.{{M}}PersistencePort", "org.springframework.stereotype.Repository", "java.util.UUID",
                "{{BASE}}.common.model.Page", "{{BASE}}.common.model.PageQuery", "java.util.Collection", "java.util.List"}));
    }

    String migration() {
        List<String> columns = new ArrayList<>();
        columns.add("\"id\" ${uuid} PRIMARY KEY");
        for (Field f : fields) {
            columns.add("\"" + f.column() + "\" " + f.t().sql() + (f.optional() ? "" : " NOT NULL")
                    + (f.ref() != null ? " REFERENCES \"" + f.refTable() + "\" (\"id\")" : ""));
        }
        columns.add("\"version\" ${bigint} NOT NULL");   // verrouillage optimiste (@Version)
        columns.add("\"created_at\" ${instant}");
        columns.add("\"updated_at\" ${instant}");
        columns.add("\"created_by\" VARCHAR(255)");   // compte auteur (AuditableEntity, rempli si l'outil auth est installé)
        columns.add("\"updated_by\" VARCHAR(255)");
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
        // unique : contrôlé par le service (les lignes supprimées gardent leur valeur, ADR-0009) ; l'index rend ce contrôle rapide.
        for (Field f : fields) {
            if (!f.rules().unique()) continue;
            String table = vars.get("table");
            sql.append("CREATE INDEX \"idx_").append(table).append("_").append(f.column()).append("\" ON \"")
                    .append(table).append("\" (\"").append(f.column()).append("\");\n");
        }
        if ("roles".equals(access)) sql.append("\n").append(roleInserts(vars.get("role"), vars.get("Ms")));
        return sql.toString();
    }

    /** Les 4 rôles d'un module ({@code post:read|create|update|delete}), donnés au profil admin. */
    static String roleInserts(String role, String Ms) {
        StringBuilder sql = new StringBuilder("-- Accès par rôle (outil auth) : donnés au profil admin ; aux autres profils par l'API (PUT /profiles/{code}).\n");
        Map<String, String> actions = new LinkedHashMap<>();
        actions.put("read", "Lire les " + Ms);
        actions.put("create", "Créer des " + Ms);
        actions.put("update", "Modifier les " + Ms);
        actions.put("delete", "Supprimer des " + Ms);
        actions.forEach((action, text) -> sql.append("INSERT INTO \"roles\" (\"code\", \"description\") VALUES ('")
                .append(role).append(':').append(action).append("', '").append(text).append("');\n"));
        actions.keySet().forEach(action -> sql.append("INSERT INTO \"profile_roles\" (\"profile_code\", \"role_code\") VALUES ('admin', '")
                .append(role).append(':').append(action).append("');\n"));
        return sql.toString();
    }

    String request() {
        List<String> extra = new ArrayList<>(fields.stream().filter(f -> !f.optional())
                .map(f -> "jakarta.validation.constraints." + f.t().constraint()).distinct().toList());
        fields.forEach(f -> extra.addAll(validationImports(f)));
        extra.add("{{BASE}}.{{pkg}}.port.api.{{M}}ServicePort");
        extra.add("{{BASE}}.{{pkg}}.model.{{M}}");
        String params = join(fields, f -> " * @param " + f.name() + " " + (f.ref() != null
                ? (f.optional() ? "facultatif : identifiant d'un " : "identifiant d'un ") + f.ref() + " existant"
                : (f.t().constraint().equals("NotBlank") ? "obligatoire, non vide" : "obligatoire") + ruleDoc(f))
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

                    /** L'état actuel, comme une requête complète : la base d'un {@code PATCH}. */
                    static {{M}}Request of({{M}} current) {
                        return new {{M}}Request({{currentArgs}});
                    }
                }
                """.replace("{{requestParams}}", params).replace("{{currentArgs}}", join(fields, f -> "current." + f.name() + "()", ", ")), imports(true, extra.toArray(String[]::new)));
    }

    String response() {
        String params = " * @param id identifiant, attribué par le serveur. Ex. {@code " + SAMPLE_ID + "}"
                + join(fields, f -> "\n * @param " + f.name() + (f.ref() != null ? " identifiant du " + f.ref() + " référencé." : "")
                + " Ex. {@code " + docExample(f) + "}", "")
                + "\n * @param version version, augmentée à chaque modification : la renvoyer dans {@code If-Match} pour modifier. Ex. {@code 0}"
                + "\n * @param createdAt date de création. Ex. {@code 2026-01-31T10:00:00Z}"
                + "\n * @param createdBy identifiant du compte qui l'a créé (absent sans authentification). Ex. {@code " + SAMPLE_ID + "}"
                + "\n * @param updatedAt date de la dernière modification. Ex. {@code 2026-01-31T10:00:00Z}"
                + "\n * @param updatedBy identifiant du compte qui l'a modifié en dernier. Ex. {@code " + SAMPLE_ID + "}"
                + join(refFields, f -> "\n * @param " + f.relation() + " le " + f.ref() + " référencé, présent si inclus ({@code ?include="
                + f.relation() + "})", "");
        List<String> extra = new ArrayList<>(List.of("{{BASE}}.{{pkg}}.model.{{M}}", "java.util.UUID", "java.util.function.Function",
                "java.time.Instant"));
        if (!refFields.isEmpty()) extra.add("com.fasterxml.jackson.annotation.JsonInclude");
        for (String r : refModels) extra.add("{{BASE}}." + r.toLowerCase() + ".controller." + r + "Response");
        return render("""
                package {{BASE}}.{{pkg}}.controller;

                %s
                // Généré. Découplé du modèle : le domaine peut évoluer sans casser les clients. Javadoc publique (/docs).
                // Relations (ADR-0012) : absentes du JSON sauf si incluses (?include=) ou prévues par le DTO ; ajoutées
                // par ./hexa relation:add entre les repères hexa (ne pas les retirer).
                /**
                 * Un {{M}}.
                 *
                {{responseParams}}
                 */
                public record {{M}}Response(UUID id, {{recordParams}}{{versionParam}}{{auditFields}}{{relationFields}}
                        // hexa:anchor relation-fields
                ) {

                    @SuppressWarnings("unchecked")
                    static {{M}}Response from({{M}} model, Function<String, Object> relations) {
                        return new {{M}}Response(model.id(), {{modelArgs}}, model.version(), model.audit().createdAt(),
                                model.audit().createdBy(), model.audit().updatedAt(), model.audit().updatedBy(){{relationValues}}
                                // hexa:anchor relation-values
                        );
                    }
                }
                """.replace("{{responseParams}}", params)
                .replace("{{relationFields}}", join(refFields, f -> "\n        , @JsonInclude(JsonInclude.Include.NON_NULL) "
                        + f.ref() + "Response " + f.relation(), ""))
                .replace("{{relationValues}}", join(refFields, f -> "\n                , (" + f.ref() + "Response) relations.apply(\""
                        + f.relation() + "\")", "")), imports(true, extra.toArray(String[]::new)));
    }

    /** Point d'entrée des relations de {{M}} : rend ses réponses avec ce qui est inclus. */
    String includes() {
        return render("""
                package {{BASE}}.{{pkg}}.controller;

                %s
                /**
                 * Réponses des {{M}} avec leurs relations (ADR-0012), chargées en lot : une requête par relation, quelle que
                 * soit la taille de la page. Chaque relation est un composant {@code Relation<{{M}}>} ({@code ./hexa relation:add}).
                 */
                @Component
                public class {{M}}Includes {

                    private final ObjectProvider<Relation<{{M}}>> relations;

                    {{M}}Includes(ObjectProvider<Relation<{{M}}>> relations) {
                        this.relations = relations;
                    }

                    /** Les réponses, avec les relations demandées ({@code ?include=}) et celles prévues par le DTO. */
                    public List<{{M}}Response> render(List<{{M}}> models, Include include) {
                        return Includes.render("{{M}}", models, include, relations.orderedStream().toList(), {{M}}::id, {{M}}Response::from);
                    }

                    public {{M}}Response render({{M}} model, Include include) {
                        return render(List.of(model), include).get(0);
                    }
                }
                """, imports(false, "{{BASE}}.common.controller.Include", "{{BASE}}.common.controller.Includes",
                "{{BASE}}.common.controller.Relation", "{{BASE}}.{{pkg}}.model.{{M}}",
                "org.springframework.beans.factory.ObjectProvider", "org.springframework.stereotype.Component", "java.util.List"));
    }

    /** belongsTo : le modèle référencé par {@code f}, inclus avec {@code ?include=<relation>}. */
    String belongsTo(Field f) throws IOException {
        String R = f.ref(), r = decapitalize(plural(R));
        String authority = f.ref().equals(model) ? ("roles".equals(access) ? vars.get("role") : null) : readRole(root, basePackage, R);
        List<String> extra = new ArrayList<>(List.of("{{BASE}}.common.controller.Include", "{{BASE}}.common.controller.Includes",
                "{{BASE}}.common.controller.Relation", "{{BASE}}.{{pkg}}.model.{{M}}",
                "{{BASE}}." + R.toLowerCase() + ".port.api." + R + "ServicePort",
                "org.springframework.beans.factory.ObjectProvider", "org.springframework.stereotype.Component",
                "java.util.List", "java.util.Map", "java.util.UUID"));
        if (!R.equals(model)) {
            extra.add("{{BASE}}." + R.toLowerCase() + ".controller." + R + "Includes");
            extra.add("{{BASE}}." + R.toLowerCase() + ".controller." + R + "Response");
        }
        if (authority != null) extra.add("org.springframework.security.access.prepost.PreAuthorize");
        return render("""
                package {{BASE}}.{{pkg}}.controller;

                %s
                /** Relation belongsTo (générée) : le {{R}} de chaque {{M}}, {@code ?include={{rel}}}, en une requête. */
                @Component
                class {{M}}{{Rel}}Relation implements Relation<{{M}}> {

                    private final {{R}}ServicePort {{rs}};
                    private final ObjectProvider<{{R}}Includes> {{r}}Includes;

                    {{M}}{{Rel}}Relation({{R}}ServicePort {{rs}}, ObjectProvider<{{R}}Includes> {{r}}Includes) {
                        this.{{rs}} = {{rs}};
                        this.{{r}}Includes = {{r}}Includes;
                    }

                    @Override
                    public String name() {
                        return "{{rel}}";
                    }

                    @Override
                    {{auth}}public Map<UUID, {{R}}Response> load(List<{{M}}> models, Include nested) {
                        Map<UUID, {{R}}Response> byId = Includes.byKey(
                                {{r}}Includes.getObject().render({{rs}}.getAll(Includes.ids(models, {{M}}::{{field}})), nested), {{R}}Response::id);
                        return Includes.perModel(models, {{M}}::id, m -> byId.get(m.{{field}}()));
                    }
                }
                """.replace("{{R}}", R).replace("{{rs}}", r).replace("{{r}}", decapitalize(R)).replace("{{Rel}}", f.Relation())
                .replace("{{rel}}", f.relation()).replace("{{field}}", f.name())
                .replace("{{auth}}", authority == null ? "" : "@PreAuthorize(\"hasAuthority('" + authority + ":read')\")\n    "),
                imports(false, extra.toArray(String[]::new)));
    }

    /** Doc du paramètre {@code include}, réécrite par relation:add. */
    static String includeDoc(List<String> relations) {
        return "relations à inclure, séparées par des virgules ({@code a.b} : sous-relation). Disponibles : "
                + (relations.isEmpty() ? "aucune." : String.join(", ", relations) + ". Ex. {@code " + relations.get(0) + "}");
    }

    /** Le rôle de lecture d'un module protégé par rôles ({@code user} pour {@code user:read}), sinon {@code null}. */
    static String readRole(Path root, String base, String model) throws IOException {
        Path controller = src(root, base, model.toLowerCase(), "application", "main", "controller/" + model + "Controller");
        if (!Files.exists(controller)) return null;
        Matcher m = Pattern.compile("hasAuthority\\('([a-z0-9-]+):read'\\)").matcher(Files.readString(controller));
        return m.find() ? m.group(1) : null;
    }

    String controller() {
        boolean refs = !refFields.isEmpty();
        String refDoc = refs ? "\n     * @throws BusinessRuleException " + join(refModels, r -> "un " + r, " ou ") + " référencé n'existe pas" : "";
        String refSig = refs ? ", BusinessRuleException" : "";
        List<String> extra = new ArrayList<>(List.of("{{BASE}}.common.controller.PageResponse", "{{BASE}}.common.model.PageQuery",
                "{{BASE}}.common.exception.NotFoundException", "{{BASE}}.common.exception.ConflictException",
                "{{BASE}}.{{pkg}}.model.{{M}}", "{{BASE}}.{{pkg}}.port.api.{{M}}ServicePort",
                "jakarta.validation.Valid", "org.springframework.http.HttpStatus", "org.springframework.http.ResponseEntity",
                "org.springframework.web.bind.annotation.DeleteMapping", "org.springframework.web.bind.annotation.GetMapping",
                "org.springframework.web.bind.annotation.PathVariable", "org.springframework.web.bind.annotation.PostMapping",
                "org.springframework.web.bind.annotation.PutMapping", "org.springframework.web.bind.annotation.RequestBody",
                "org.springframework.web.bind.annotation.RequestMapping", "org.springframework.web.bind.annotation.RequestParam",
                "org.springframework.web.bind.annotation.ResponseStatus", "org.springframework.web.bind.annotation.RestController",
                "{{BASE}}.common.controller.Include", "{{BASE}}.common.model.Page", "java.net.URI", "java.util.UUID",
                "{{BASE}}.common.controller.Sorting", "java.util.Set", "java.time.Instant", "{{BASE}}.common.controller.ETags",
                "org.springframework.web.bind.annotation.RequestHeader",
                "org.springframework.web.bind.annotation.PatchMapping", "{{BASE}}.common.controller.MergePatch",
                "tools.jackson.databind.JsonNode", "java.util.Objects",
                "org.springframework.format.annotation.DateTimeFormat"));
        if (refs) extra.add("{{BASE}}.common.exception.BusinessRuleException");
        if (fields.stream().anyMatch(f -> f.ref() != null || IN_TYPES.contains(f.type()))) extra.add("java.util.List");
        for (Field f : fields) {
            boolean filtered = RANGE_TYPES.contains(f.type()) || f.type().equals("Enum");
            if (f.ref() == null && filtered && f.t().importName() != null) extra.add(f.t().importName());
        }
        if ("roles".equals(access)) extra.add("org.springframework.security.access.prepost.PreAuthorize");
        return render("""
                package {{BASE}}.{{pkg}}.controller;

                %s
                // Généré. La Javadoc de ce fichier EST la documentation publique de l'API (/docs) : la tenir à jour
                // en ajoutant des règles (docs/API-DOC.md).
                /**
                 * Les {{Ms}}.
                 *
                 * Liste paginée, création, lecture, remplacement complet, modification partielle et suppression. Les
                 * relations s'incluent dans les réponses avec {@code ?include=} (ex. {@code ?include=a,b.c}, 3 niveaux au plus).
                 */
                @RestController
                @RequestMapping("/{{path}}")
                public class {{M}}Controller {

                    private static final Set<String> SORTABLE = Set.of({{sortable}});

                    private final {{M}}ServicePort {{ms}};
                    private final {{M}}Includes includes;

                    public {{M}}Controller({{M}}ServicePort {{ms}}, {{M}}Includes includes) {
                        this.{{ms}} = {{ms}};
                        this.includes = includes;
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
                        return ResponseEntity.created(URI.create("/{{path}}/" + created.id())).body(includes.render(created, Include.NONE));
                    }

                    /**
                     * Lister les {{Ms}}, page par page.
                     *
                     * Filtres facultatifs, combinés (ET). Sans {@code sort} : du plus ancien au plus récent. Un filtre ou
                     * un tri fréquent sur une grosse table mérite un index ({@code ./hexa index:add}).
                     *
                     * @param page    numéro de page, à partir de 0. Ex. {@code 0}
                     * @param size    taille de page, de 1 à 100. Ex. {@code 20}
                     * @param sort    ordre : champs séparés par des virgules, {@code -} devant pour décroissant ({{sortDoc}}). Ex. {@code -createdAt}
                     * {{listDoc}}
                     * @param include {{includeDoc}}
                     * @return la page demandée
                     */
                    @GetMapping
                    {{preRead}}public PageResponse<{{M}}Response> list{{Ms}}(
                            {{listParams}}) {
                        PageQuery query = {{listQuery}};
                        Page<{{M}}> result = {{ms}}.list(query);
                        return PageResponse.of(result, includes.render(result.items(), Include.parse(include)));
                    }

                    /**
                     * Lire un {{M}}.
                     *
                     * @param id      identifiant du {{M}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                     * @param include {{includeDoc}}
                     * @return le {{M}}
                     * @header ETag sa version, à renvoyer dans {@code If-Match} pour le modifier
                     * @throws NotFoundException aucun {{M}} avec cet identifiant
                     */
                    @GetMapping("/{id}")
                    {{preRead}}public ResponseEntity<{{M}}Response> get{{M}}(@PathVariable UUID id, @RequestParam(required = false) String include)
                            throws NotFoundException {
                        {{M}} found = {{ms}}.get(id);
                        return ResponseEntity.ok().eTag(ETags.of(found.version())).body(includes.render(found, Include.parse(include)));
                    }

                    /**
                     * Remplacer un {{M}}.
                     *
                     * Remplacement complet : tous les champs sont requis. Avec {@code If-Match} (l'{@code ETag} lu),
                     * refusé si le {{M}} a changé depuis : personne n'écrase sans le savoir la modification d'un autre.
                     *
                     * @param id      identifiant du {{M}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                     * @param ifMatch facultatif, recommandé : la version lue (en-tête {@code ETag}). Ex. {@code "0"}
                     * @param request les nouvelles données
                     * @return le {{M}} modifié
                     * @header ETag sa nouvelle version
                     * @throws NotFoundException aucun {{M}} avec cet identifiant{{refDoc}}
                     * @throws ConflictException le {{M}} a changé depuis la version {@code If-Match} (relire, puis réessayer)
                     */
                    @PutMapping("/{id}")
                    {{preUpdate}}public ResponseEntity<{{M}}Response> update{{M}}(@PathVariable UUID id,
                            @RequestHeader(value = "If-Match", required = false) String ifMatch,
                            @Valid @RequestBody {{M}}Request request) throws NotFoundException, ConflictException{{refSig}} {
                        {{M}} updated = {{ms}}.update(id, request.toCommand(), ETags.version(ifMatch));
                        return ResponseEntity.ok().eTag(ETags.of(updated.version())).body(includes.render(updated, Include.NONE));
                    }

                    /**
                     * Modifier une partie d'un {{M}}.
                     *
                     * JSON Merge Patch (RFC 7396) : seuls les champs envoyés changent, {@code null} efface un champ
                     * facultatif ; le résultat suit les mêmes règles qu'un remplacement.
                     * Refusé si le {{M}} change pendant la modification, ou depuis la version {@code If-Match}.
                     *
                     * @param id      identifiant du {{M}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                     * @param ifMatch facultatif, recommandé : la version lue (en-tête {@code ETag}). Ex. {@code "0"}
                     * @param changes les champs à changer, parmi ceux d'un remplacement
                     * @return le {{M}} modifié
                     * @header ETag sa nouvelle version
                     * @throws NotFoundException aucun {{M}} avec cet identifiant{{refDoc}}
                     * @throws ConflictException le {{M}} a changé depuis la version {@code If-Match} (relire, puis réessayer)
                     */
                    @PatchMapping(value = "/{id}", consumes = {"application/merge-patch+json", "application/json"})
                    {{preUpdate}}public ResponseEntity<{{M}}Response> patch{{M}}(@PathVariable UUID id,
                            @RequestHeader(value = "If-Match", required = false) String ifMatch,
                            @RequestBody JsonNode changes) throws NotFoundException, ConflictException{{refSig}} {
                        {{M}} current = {{ms}}.get(id);
                        {{M}}Request request = MergePatch.apply({{M}}Request.of(current), changes);
                        Long version = Objects.requireNonNullElse(ETags.version(ifMatch), current.version());
                        {{M}} updated = {{ms}}.update(id, request.toCommand(), version);
                        return ResponseEntity.ok().eTag(ETags.of(updated.version())).body(includes.render(updated, Include.NONE));
                    }

                    /**
                     * Supprimer un {{M}}.
                     *
                     * Le {{M}} n'est plus visible dans l'API, mais il est conservé (suppression logique) : les données
                     * qui le référencent gardent leur référence, sauf règle de ses relations (suppression en cascade,
                     * ou refus tant qu'il en reste). Il ne peut plus être référencé à nouveau.
                     *
                     * @param id identifiant du {{M}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                     * @return le {{M}} est supprimé
                     * @throws NotFoundException aucun {{M}} avec cet identifiant
                     * @throws ConflictException une relation interdit la suppression tant qu'il en dépend des données
                     */
                    @DeleteMapping("/{id}")
                    @ResponseStatus(HttpStatus.NO_CONTENT)
                    {{preDelete}}public void delete{{M}}(@PathVariable UUID id) throws NotFoundException, ConflictException {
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
                "{{BASE}}.common.port.spi.DeletionRulesPort",
                "org.springframework.context.annotation.Bean", "org.springframework.context.annotation.Configuration"));
        for (String r : refModels) extra.add("{{BASE}}." + r.toLowerCase() + ".port.spi." + r + "PersistencePort");
        return render("""
                package {{BASE}}.{{pkg}};

                %s
                /** Câblage du module {{pkg}} (généré) : le service du domaine devient un bean et reçoit ses ports SPI. */
                @Configuration
                public class {{M}}Configuration {

                    @Bean
                    {{M}}ServicePort {{m}}Service({{M}}PersistencePort {{ms}}, DeletionRulesPort deletions{{refCtorParams}}) {
                        return new {{M}}Service({{ms}}, deletions{{refArgs}});
                    }
                }
                """, imports(false, extra.toArray(String[]::new)));
    }

    String functionalTest() {
        String includeTest = refFields.isEmpty() ? "" : """

                    @Test
                    void the_{{relSnake}}_is_included_on_demand() throws Exception {
                        String {{rel}}Id = {{RefTest}}.createOne(this);
                        String id = createOne(this, "{{field}}", {{rel}}Id);

                        assertThat(get(PATH + "/" + id).body().has("{{rel}}")).isFalse();
                        Reply included = get(PATH + "/" + id + "?include={{rel}}");
                        assertThat(included.status()).as(included.raw().body()).isEqualTo(200);
                        assertThat(included.body().at("/{{rel}}/id").asString()).isEqualTo({{rel}}Id);
                        Reply listed = get(PATH + "?size=100&include={{rel}}");
                        assertThat(listed.status()).as(listed.raw().body()).isEqualTo(200);
                        assertThat(get(PATH + "/" + id + "?include=unknown").status()).isEqualTo(400);
                    }
                """.replace("{{relSnake}}", refFields.isEmpty() ? "" : separated(refFields.get(0).relation(), "_"))
                .replace("{{rel}}", refFields.isEmpty() ? "" : refFields.get(0).relation())
                .replace("{{field}}", refFields.isEmpty() ? "" : refFields.get(0).name())
                .replace("{{RefTest}}", refFields.isEmpty() || refFields.get(0).ref().equals(model) ? "{{M}}CrudTest"
                        : refFields.get(0).ref() + "CrudTest");
        String refTests = requiredRefs().isEmpty() ? "" : """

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
                """.replace("{{randomRefs}}", join(requiredRefs(), f -> "UUID.randomUUID()", ", "))
                .replace("{{FirstRef}}", requiredRefs().isEmpty() ? "" : requiredRefs().get(0).ref())
                .replace("{{firstRefLower}}", requiredRefs().isEmpty() ? "" : separated(requiredRefs().get(0).ref(), "_"))
                .replace("{{firstRefField}}", requiredRefs().isEmpty() ? "" : requiredRefs().get(0).name())
                .replace("{{refsWithFirst}}", refsWithFirst());
        List<String> extra = new ArrayList<>(List.of("{{BASE}}.FunctionalTest", "org.junit.jupiter.api.Test",
                "tools.jackson.databind.JsonNode", "tools.jackson.databind.node.ObjectNode", "java.util.List", "java.util.UUID",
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

                    /** Crée un {{M}} dont {@code field} vaut {@code value} (ex. le parent d'une relation) ; retourne son id. */
                    public static String createOne(FunctionalTest api, String field, String value) throws Exception {
                        ObjectNode body = (ObjectNode) api.json(body(api));
                        body.put(field, value);
                        Reply reply = api.send("POST", PATH, body.toString());
                        assertThat(reply.status()).as(reply.raw().body()).isEqualTo(201);
                        return reply.body().get("id").asString();
                    }

                    static String body(FunctionalTest api) throws Exception {
                {{bodyReturn}}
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
                        assertThat(fetched.body().hasNonNull("createdAt")).as("createdAt").isTrue();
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
                    void an_update_with_a_stale_version_is_a_conflict() throws Exception {
                        String id = createOne(this);
                        String etag = get(PATH + "/" + id).raw().headers().firstValue("ETag").orElseThrow();

                        assertThat(put(id, etag, body(this)).status()).isEqualTo(200);
                        assertThat(put(id, "\\\"999\\\"", body(this)).status()).isEqualTo(409);
                    }

                    private Reply put(String id, String ifMatch, String body) throws Exception {
                        return send(request(PATH + "/" + id).header("Content-Type", "application/json").header("If-Match", ifMatch)
                                .PUT(java.net.http.HttpRequest.BodyPublishers.ofString(body)));
                    }

                    @Test
                    void the_list_filters_and_sorts() throws Exception {
                        String id = createOne(this);

                        Reply found = get(PATH + "?size=100&sort=-createdAt&createdAtFrom=2000-01-01T00:00:00Z{{filterParam}}{{searchParam}}");
                        assertThat(found.status()).as(found.raw().body()).isEqualTo(200);
                        assertThat(found.body().get("items").get(0).get("id").asString()).isEqualTo(id);
                        assertThat(get(PATH + "?createdAtTo=2000-01-01T00:00:00Z").body().get("totalElements").asLong()).isZero();
                        assertThat(get(PATH + "?sort=unknown").status()).isEqualTo(400);
                    }

                    @Test
                    void an_invalid_body_is_400_with_field_errors() throws Exception {
                        Reply reply = send("POST", PATH, "{}");

                        assertThat(reply.status()).isEqualTo(400);
                        assertThat(reply.body().at("/errors/{{firstField}}").isMissingNode()).isFalse();
                    }

                    @Test
                    void a_creation_retried_with_the_same_idempotency_key_runs_once() throws Exception {
                        String body = body(this), key = UUID.randomUUID().toString();

                        Reply first = post(key, body);
                        Reply retried = post(key, body);
                        assertThat(first.status()).as(first.raw().body()).isEqualTo(201);
                        assertThat(retried.status()).isEqualTo(201);
                        assertThat(retried.body().get("id")).isEqualTo(first.body().get("id"));
                        assertThat(retried.raw().headers().firstValue("Location")).isEqualTo(first.raw().headers().firstValue("Location"));
                        assertThat(retried.raw().headers().firstValue("Idempotent-Replayed")).hasValue("true");
                        assertThat(post(key, "{}").status()).isEqualTo(422);
                    }

                    private Reply post(String idempotencyKey, String body) throws Exception {
                        return send(request(PATH).header("Content-Type", "application/json").header("Idempotency-Key", idempotencyKey)
                                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)));
                    }

                    @Test
                    void a_patch_keeps_the_fields_not_sent() throws Exception {
                        String id = createOne(this);
                        JsonNode before = get(PATH + "/" + id).body();
                        ObjectNode changes = (ObjectNode) json("{}");
                        changes.set("{{firstField}}", before.get("{{firstField}}"));

                        Reply patched = send("PATCH", PATH + "/" + id, changes.toString());
                        assertThat(patched.status()).as(patched.raw().body()).isEqualTo(200);
                        for (String field : FIELDS) {
                            assertThat(patched.body().get(field)).as(field).isEqualTo(before.get(field));
                        }

                        Reply cleared = send("PATCH", PATH + "/" + id, changes.putNull("{{firstField}}").toString());
                        assertThat(cleared.status()).isEqualTo(400);
                        assertThat(cleared.body().at("/errors/{{firstField}}").isMissingNode()).isFalse();
                        assertThat(send("PATCH", PATH + "/" + id, ((ObjectNode) json("{}")).put("unknown", 1).toString()).status())
                                .isEqualTo(400);
                    }

                    @Test
                    void an_unknown_id_is_404() throws Exception {
                        assertThat(get(PATH + "/00000000-0000-0000-0000-000000000000").status()).isEqualTo(404);
                        assertThat(send("DELETE", PATH + "/00000000-0000-0000-0000-000000000000", null).status()).isEqualTo(404);
                    }
                """ + refTests + includeTest + ruleTests() + accessTests() + """
                }
                """, imports(false, extra.toArray(String[]::new)));
    }

    /** Corps de {@code body(api)} : BODY, avec une valeur neuve pour chaque champ unique (plusieurs créations par test). */
    String bodyReturn() {
        List<Field> uniques = fields.stream().filter(f -> f.rules().unique()).toList();
        if (uniques.isEmpty()) return "        return BODY" + vars.get("bodyArgs") + ";";
        return "        ObjectNode body = (ObjectNode) api.json(BODY" + vars.get("bodyArgs") + ");\n" + join(uniques, f -> "        body.put(\"" + f.name()
                + "\", " + uniqueSample(f) + (Set.of("String", "Integer", "Long").contains(f.type()) ? "" : ".toString()") + ");   // unique\n", "")
                + "        return body.toString();";
    }

    /** Règles : un doublon d'un champ unique → 409 ; une valeur hors règles (bornes, format) → 400. */
    String ruleTests() {
        StringBuilder out = new StringBuilder();
        fields.stream().filter(f -> f.rules().unique()).findFirst().ifPresent(f -> out.append("""

                    @Test
                    void a_duplicate_%s_is_a_conflict() throws Exception {
                        String body = body(this);

                        assertThat(send("POST", PATH, body).status()).isEqualTo(201);
                        assertThat(send("POST", PATH, body).status()).isEqualTo(409);
                    }
                """.formatted(separated(f.name(), "_"))));
        fields.stream().filter(f -> invalidSample(f) != null).findFirst().ifPresent(f -> out.append("""

                    @Test
                    void a_%s_out_of_its_rules_is_400() throws Exception {
                        ObjectNode body = (ObjectNode) json(body(this));
                        body.put("%s", %s);

                        Reply reply = send("POST", PATH, body.toString());
                        assertThat(reply.status()).isEqualTo(400);
                        assertThat(reply.body().at("/errors/%s").isMissingNode()).isFalse();
                    }
                """.formatted(separated(f.name(), "_"), f.name(), invalidSample(f), f.name())));
        return out.toString();
    }

    /** Une valeur JSON (expression Java pour {@code ObjectNode.put}) qui enfreint les règles du champ, ou {@code null}. */
    static String invalidSample(Field f) {
        Rules r = f.rules();
        if ("email".equals(r.format())) return "\"not-an-email\"";
        if ("url".equals(r.format())) return "\"example.com\"";
        boolean text = f.type().equals("String") || f.type().equals("Text");
        if (text && r.max() != null) return "\"x\".repeat(" + (Integer.parseInt(r.max()) + 1) + ")";
        if (text && r.min() != null && Integer.parseInt(r.min()) > 1) return "\"x\".repeat(" + (Integer.parseInt(r.min()) - 1) + ")";
        if (text) return null;
        String bound = r.max() != null ? r.max() : r.min();
        if (bound == null) return null;
        java.math.BigDecimal out = new java.math.BigDecimal(bound).add(r.max() != null ? java.math.BigDecimal.ONE : java.math.BigDecimal.ONE.negate());
        return switch (f.type()) {
            case "Integer", "Long" -> out.toPlainString() + "L";
            case "Double" -> out.toPlainString() + "d";
            default -> "new java.math.BigDecimal(\"" + out.toPlainString() + "\")";
        };
    }

    /** Outil auth : qui passe (anonyme, compte sans le rôle). */
    String accessTests() {
        if (access == null) return "";
        return switch (access) {
            case "roles" -> ROLE_TEST;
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

    static final String ROLE_TEST = """

                @Test
                void access_needs_a_token_and_the_role() throws Exception {
                    assertThat(anonymous().get(PATH).status()).isEqualTo(401);

                    as(TestAuthentication.userToken(this, "{{pkg}}-" + UUID.randomUUID() + "@example.com"));
                    assertThat(get(PATH).status()).as("{{role}}:read missing").isEqualTo(403);
                }
            """;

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
    // Outil auth ajouté après des modules

    /**
     * Verrouille par rôle chaque module généré sans l'outil auth, comme s'il avait été généré avec ({@code --access=roles}) :
     * {@code @PreAuthorize} sur ses endpoints et ses relations, test d'accès, migration de ses rôles (donnés au profil admin).
     * Appelé par {@code ./hexa feature:add auth-…} ; sans effet sur un module déjà passé par l'outil auth (test d'accès présent).
     */
    static void protect(Path root, String base) throws IOException {
        Path tests = root.resolve("launcher/src/test/java").resolve(base.replace('.', '/'));
        List<Path> crudTests;
        try (Stream<Path> files = Files.isDirectory(tests) ? Files.walk(tests, 2) : Stream.empty()) {
            crudTests = files.filter(p -> p.getFileName().toString().endsWith("CrudTest.java")).sorted().toList();
        }
        Path migrations = root.resolve("launcher/src/main/resources/db/migration");
        for (Path test : crudTests) {
            String text = Files.readString(test);
            if (!text.contains("(généré)") || text.contains("void access_")) continue;
            String M = test.getFileName().toString().replace("CrudTest.java", ""), pkg = test.getParent().getFileName().toString();
            String role = separated(M, "-");
            Path controller = src(root, base, pkg, "application", "main", "controller/" + M + "Controller");
            Path entity = src(root, base, pkg, "infrastructure", "main", "adapter/" + M + "Entity");
            Matcher list = Pattern.compile("PageResponse<" + M + "Response> list(\\w+)\\(").matcher(Files.exists(controller) ? Files.readString(controller) : "");
            if (!list.find() || !Files.exists(entity)) {
                System.out.println("  ⚠️  " + M + " : contrôleur ou entité introuvable (modifié à la main ?) — à verrouiller à la main.");
                continue;
            }
            try (Stream<Path> files = Files.list(controller.getParent())) {
                for (Path file : files.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
                    String source = Files.readString(file);
                    String locked = lock(source, role, file.equals(controller));
                    if (locked.equals(source)) continue;
                    Files.writeString(file, withImport(locked, "org.springframework.security.access.prepost.PreAuthorize"));
                    System.out.println("  ~ " + root.relativize(file));
                }
            }
            int end = text.lastIndexOf('}');
            Files.writeString(test, withImport(text.substring(0, end) + ROLE_TEST.replace("{{pkg}}", pkg).replace("{{role}}", role)
                    + text.substring(end), base + ".auth.TestAuthentication"));
            System.out.println("  ~ " + root.relativize(test));
            Path migration = migrations.resolve("V" + nextMigrationVersion(migrations) + "__roles_" + tableOf(entity) + ".sql");
            Files.writeString(migration, roleInserts(role, list.group(1)));
            System.out.println("  + " + root.relativize(migration));
            System.out.println("  " + M + " : rôles " + role + ":read|create|update|delete, donnés au profil admin.");
        }
    }

    /**
     * {@code @PreAuthorize} devant chaque endpoint et chaque {@code load} de relation qui n'en a pas, comme à la génération :
     * contrôleur du module : rôle de l'action ; sous-ressource (relation) : lire = lire les deux modèles, modifier = modifier
     * celui du module ; {@code load} (include) : lire le modèle inclus.
     */
    static String lock(String source, String role, boolean main) {
        String[] lines = source.split("\n", -1);
        StringBuilder out = new StringBuilder();
        String verb = null;
        boolean guarded = false;
        for (String line : lines) {
            Matcher mapping = Pattern.compile("^    @(Get|Post|Put|Patch|Delete)Mapping\\b").matcher(line);
            if (mapping.find()) verb = mapping.group(1);
            if (line.startsWith("    @PreAuthorize(")) guarded = true;
            if (line.startsWith("    public ")) {
                List<String> models = new ArrayList<>();
                Matcher response = Pattern.compile("(\\w+)Response\\b").matcher(line);
                while (response.find()) if (!response.group(1).equals("Page")) models.add(separated(response.group(1), "-"));
                String rule = null;
                if (verb != null) {
                    rule = switch (verb) {
                        case "Post" -> "hasAuthority('" + role + ":create')";
                        case "Get" -> main || models.isEmpty() || models.get(0).equals(role) ? "hasAuthority('" + role + ":read')"
                                : "hasAuthority('" + role + ":read') and hasAuthority('" + models.get(0) + ":read')";
                        case "Delete" -> "hasAuthority('" + role + (main ? ":delete')" : ":update')");
                        default -> "hasAuthority('" + role + ":update')";
                    };
                } else if (line.matches(".* load\\(.*") && !models.isEmpty()) {
                    rule = "hasAuthority('" + models.get(0) + ":read')";
                }
                if (rule != null && !guarded) out.append("    @PreAuthorize(\"").append(rule).append("\")\n");
                verb = null;
                guarded = false;
            }
            out.append(line).append('\n');
        }
        return out.substring(0, out.length() - 1);
    }

    /** Ajoute {@code import name;} au bloc d'imports (trié, comme à la génération), s'il n'y est pas. */
    static String withImport(String source, String name) {
        if (source.contains("import " + name + ";")) return source;
        Matcher block = Pattern.compile("(?m)(^import (?!static )[\\w.]+;\\n)+").matcher(source);
        if (!block.find()) return source.replaceFirst("(?m)^(package [\\w.]+;\\n)", "$1\nimport " + name + ";\n");
        TreeSet<String> imports = new TreeSet<>(List.of(block.group().split("\n")));
        imports.add("import " + name + ";");
        return source.substring(0, block.start()) + String.join("\n", imports) + "\n" + source.substring(block.end());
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
                for (Path p : files.toList()) {
                    String text = Files.readString(p);
                    if (p.getFileName().toString().endsWith("__create_" + table + ".sql")
                            || p.getFileName().toString().endsWith("__roles_" + table + ".sql")
                            || text.startsWith("-- Index (./hexa index:add)") && text.contains(" ON \"" + table + "\" (")) migrations.add(p);
                }
            }
            Path vendors = migrationDir.resolveSibling("vendor");   // index plein texte (./hexa search:index)
            if (Files.isDirectory(vendors)) {
                try (Stream<Path> files = Files.walk(vendors)) {
                    files.filter(p -> p.getFileName().toString().endsWith("__fulltext_" + table + ".sql")).forEach(migrations::add);
                }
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
        for (Path m : migrations) {
            Files.delete(m);
            if (m.getParent().getParent().getFileName().toString().equals("vendor")) {
                try (Stream<Path> left = Files.list(m.getParent())) {
                    if (left.findAny().isEmpty()) Files.delete(m.getParent());
                }
                try (Stream<Path> left = Files.list(m.getParent().getParent())) {
                    if (left.findAny().isEmpty()) Files.delete(m.getParent().getParent());
                }
            }
        }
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
        String out = substitute(template.replaceFirst("%s\n", Matcher.quoteReplacement(imports)));
        Matcher pkg = Pattern.compile("(?m)^package ([\\w.]+);").matcher(out);
        // Un type du même package (énumération du modèle) ne s'importe pas.
        return pkg.find() ? out.replaceAll("(?m)^import " + Pattern.quote(pkg.group(1)) + "\\.\\w+;\\n", "") : out;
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

    /** Les règles, en clair, pour la doc d'API : « , 3 à 120 caractères, unique ». */
    static String ruleDoc(Field f) {
        Rules r = f.rules();
        boolean text = f.type().equals("String") || f.type().equals("Text");
        String bounds = r.min() != null && r.max() != null ? r.min() + " à " + r.max()
                : r.min() != null ? "au moins " + r.min() : r.max() != null ? "au plus " + r.max() : null;
        List<String> out = new ArrayList<>();
        if (bounds != null) out.add(bounds + (text ? " caractères" : ""));
        if (r.format() != null) out.add(r.format().equals("email") ? "adresse e-mail" : "URL http(s)");
        if (f.type().equals("Enum")) out.add("l'une de : " + String.join(", ", f.values()));
        if (r.unique()) out.add("unique (sinon 409)");
        return out.isEmpty() ? "" : ", " + String.join(", ", out);
    }

    static String docExample(Field f) {
        if (f.ref() != null) return SAMPLE_ID;
        if ("email".equals(f.rules().format())) return "alice.martin@example.com";
        if ("url".equals(f.rules().format())) return "https://example.com";
        return switch (f.type()) {
            case "Enum" -> f.values().get(0);
            case "Text" -> "Un texte long, sur plusieurs paragraphes.";
            case "LocalDateTime" -> "2026-01-31T10:00:00";
            case "String" -> {
                String lower = f.name().toLowerCase();
                yield TEXT_EXAMPLES.entrySet().stream().filter(e -> lower.contains(e.getKey()))
                        .map(Map.Entry::getValue).findFirst().orElse("exemple");
            }
            case "Integer", "Long" -> sampleNumber(f, "42");
            case "Double" -> sampleNumber(f, "4.2");
            case "Boolean" -> "true";
            case "BigDecimal" -> sampleNumber(f, "19.99");
            case "LocalDate" -> "2026-01-31";
            case "Instant" -> "2026-01-31T10:00:00Z";
            default -> SAMPLE_ID;
        };
    }

    /** Échantillons Java où la 1re référence est inconnue. */
    String badRefSamples() {
        Field first = refFields.get(0);
        return join(fields, f -> f == first ? "UUID.randomUUID()" : javaSample(f), ", ");
    }

    /** Arguments de BODY.formatted(...) où la 1re référence est {@code referencedId}. */
    String refsWithFirst() {
        if (requiredRefs().isEmpty()) return "";
        Field first = requiredRefs().get(0);
        return join(requiredRefs(), f -> f == first ? "referencedId" : f.ref() + "CrudTest.createOne(this)", ", ");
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
        // Une seule suite de versions pour db/migration et db/vendor/<base> (lus ensemble par Flyway).
        if (Files.isDirectory(migrations)) {
            try (Stream<Path> files = Files.walk(migrations.getParent())) {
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

    /** La persistance qui vérifie une référence : celle du modèle lui-même pour une auto-référence. */
    String persistenceOf(Field f) {
        return f.ref().equals(model) ? vars.get("ms") : persistence(f.ref());
    }

    List<Field> requiredRefs() {
        return refFields.stream().filter(f -> !f.optional()).toList();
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

    static String capitalize(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    static String decapitalize(String s) {
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    // ------------------------------------------------------------------------------------------------
    // Relations entre modèles : ./hexa relation:add | relation:remove (ADR-0012, docs/GENERATEUR.md)

    static final String RELATION_USAGE = """
            Usage : ./hexa relation:add <A> hasMany|hasOne <B> [--fk=<champ de B>] [--as=<nom>] [--on-delete=keep|cascade|restrict] [--preload]
                    ./hexa relation:add <A> belongsToMany <B> [--as=<nom>] [--preload]
                    ./hexa relation:add <A> hasManyThrough <B> --through=<C> [--fk=<champ de B vers C>] [--through-fk=<champ de C vers A>] [--as=<nom>] [--preload]
                    ./hexa relation:remove <A> <nom> [--yes]
              ex.   ./hexa relation:add User hasMany Post --on-delete=cascade
                    ./hexa relation:add Post belongsToMany Tag
                    ./hexa relation:add Country hasManyThrough Post --through=User
            belongsTo : un champ du module (author:User, parent:Category:optional), à sa création.""";

    /** Ce que le générateur relit d'un module déjà généré. {@code refs} : champ → modèle référencé (belongsTo). */
    record ModelInfo(String M, String pkg, String Ms, String path, String table, String readRole, String updateRole,
                     Map<String, String> refs) {}

    static ModelInfo info(Path root, String base, String M) throws IOException {
        String pkg = M.toLowerCase();
        Path controller = src(root, base, pkg, "application", "main", "controller/" + M + "Controller");
        Path port = src(root, base, pkg, "domain", "main", "port/api/" + M + "ServicePort");
        Path entity = src(root, base, pkg, "infrastructure", "main", "adapter/" + M + "Entity");
        if (!Files.exists(controller) || !Files.exists(port) || !Files.exists(entity)) {
            fail("Modèle « " + M + " » introuvable : générez-le d'abord (./hexa module:create " + M + " …).");
        }
        if (!Files.exists(src(root, base, pkg, "application", "main", "controller/" + M + "Includes"))) {
            fail(M + " a été généré avant les relations (" + M + "Includes absent) : voir docs/GENERATEUR.md › Relations.");
        }
        String c = Files.readString(controller);
        Matcher path = Pattern.compile("@RequestMapping\\(\"(/[^\"]+)\"\\)").matcher(c);
        Matcher list = Pattern.compile("PageResponse<" + M + "Response> list(\\w+)\\(").matcher(c);
        if (!path.find() || !list.find()) fail(controller + " : @RequestMapping ou list…() introuvable (modifié à la main ?).");
        Matcher update = Pattern.compile("hasAuthority\\('([a-z0-9-]+):update'\\)").matcher(c);
        Map<String, String> refs = new LinkedHashMap<>();
        Matcher r = Pattern.compile("// relation: (\\w+) → (\\w+)").matcher(Files.readString(port));
        while (r.find()) refs.put(r.group(1), r.group(2));
        return new ModelInfo(M, pkg, list.group(1), path.group(1), tableOf(entity), readRole(root, base, M),
                update.find() ? update.group(1) : null, refs);
    }

    static void relation(Path root, String base, List<String> args) throws IOException {
        List<String> positional = new ArrayList<>();
        Map<String, String> options = new HashMap<>();
        boolean preload = false, yes = false;
        for (String arg : args) {
            if (arg.equals("--preload")) preload = true;
            else if (arg.equals("--yes")) yes = true;
            else if (arg.startsWith("--") && arg.contains("=")) options.put(arg.substring(2, arg.indexOf('=')), arg.substring(arg.indexOf('=') + 1));
            else if (arg.startsWith("--")) fail("Option inconnue « " + arg + " ».\n" + RELATION_USAGE);
            else positional.add(arg);
        }
        for (String key : options.keySet()) {
            if (!Set.of("fk", "as", "on-delete", "through", "through-fk").contains(key)) fail("Option inconnue « --" + key + " ».\n" + RELATION_USAGE);
        }
        if (positional.size() == 3 && positional.get(0).equals("remove")) {
            removeRelation(root, base, positional.get(1), positional.get(2), yes);
        } else if (positional.size() == 4 && positional.get(0).equals("add")) {
            new RelationGenerator(root, base, positional.get(1), positional.get(2), positional.get(3), options, preload).run();
        } else {
            fail(RELATION_USAGE);
        }
    }

    /** {@code relation:add} : fichiers nouveaux, plus les champs de la relation dans la réponse de A (entre repères). */
    static final class RelationGenerator {

        static final Set<String> KINDS = Set.of("hasMany", "hasOne", "belongsToMany", "hasManyThrough");

        final Path root;
        final String base, kind, name, onDelete;
        final ModelInfo a, b, c;
        final boolean preload;
        final Map<String, String> vars = new HashMap<>();

        RelationGenerator(Path root, String base, String A, String kind, String B, Map<String, String> options, boolean preload)
                throws IOException {
            this.root = root;
            this.base = base;
            this.kind = kind;
            this.preload = preload;
            if (!KINDS.contains(kind)) fail("Relation « " + kind + " » inconnue : hasMany, hasOne, belongsToMany, hasManyThrough.\n" + RELATION_USAGE);
            this.a = info(root, base, A);
            this.b = info(root, base, B);
            this.c = kind.equals("hasManyThrough") ? info(root, base, require(options, "through")) : null;
            this.name = options.getOrDefault("as", kind.equals("hasOne") ? decapitalize(B) : decapitalize(b.Ms()));
            if (!name.matches("[a-z][A-Za-z0-9]*")) fail("Nom de relation invalide « " + name + " » : camelCase attendu (--as=…).");
            this.onDelete = options.getOrDefault("on-delete", "keep");
            if (!List.of("keep", "cascade", "restrict").contains(onDelete)) fail("--on-delete=" + onDelete + " : keep, cascade ou restrict.");
            if (options.containsKey("on-delete") && !Set.of("hasMany", "hasOne").contains(kind)) {
                fail("--on-delete ne vaut que pour hasMany et hasOne (belongsToMany : les liens sont toujours retirés).");
            }

            Path response = file("application", "main", a, "controller/" + A + "Response");
            String text = Files.readString(response);
            if (text.contains("relations.apply(\"" + name + "\")") || Pattern.compile("\\s" + name + "\\s*[,)\\n]").matcher(text.substring(0,
                    text.indexOf(") {"))).find()) {
                fail(A + "Response a déjà un champ « " + name + " » : choisir un autre nom (--as=…).");
            }

            vars.put("BASE", base);
            put("A", a);
            put("B", b);
            vars.put("name", name);
            vars.put("Name", capitalize(name));
            vars.put("nameSnake", separated(name, "_"));
            vars.put("namePath", separated(name, "-"));
            vars.put("as", A.equals(B) ? "owners" : decapitalize(a.Ms()));
            vars.put("preloaded", preload ? """

                        @Override
                        public boolean preloaded() {
                            return true;
                        }
                    """ : "");
            vars.put("readAuth", auth(b.readRole(), "read"));
            vars.put("lazyAuth", lazyAuth());
            vars.put("updateAuth", auth(a.updateRole(), "update"));

            switch (kind) {
                case "hasMany", "hasOne" -> {
                    String fk = foreignKey(b, A, options.get("fk"), "--fk");
                    vars.put("fk", fk);
                    vars.put("FkRel", capitalize(fk.substring(0, fk.length() - 2)));
                }
                case "belongsToMany" -> {
                    if (A.equals(B)) fail("belongsToMany d'un modèle vers lui-même : non pris en charge (table de liaison à écrire à la main).");
                    vars.put("pivot", separated(A, "_") + "_" + separated(name, "_"));
                    vars.put("aCol", separated(A, "_") + "_id");
                    vars.put("bCol", separated(B, "_") + "_id");
                }
                default -> {
                    if (Set.of(A, B, c.M()).size() < 3) fail("hasManyThrough : A, B et C doivent être trois modèles différents.");
                    put("C", c);
                    String throughFk = foreignKey(c, A, options.get("through-fk"), "--through-fk");
                    String fk = foreignKey(b, c.M(), options.get("fk"), "--fk");
                    vars.put("fk", fk);
                    vars.put("FkRel", capitalize(fk.substring(0, fk.length() - 2)));
                    vars.put("throughFk", throughFk);
                    vars.put("ThroughFkRel", capitalize(throughFk.substring(0, throughFk.length() - 2)));
                }
            }
        }

        static String require(Map<String, String> options, String key) {
            if (!options.containsKey(key)) fail("--" + key + "=<Modèle> est obligatoire ici.\n" + RELATION_USAGE);
            return options.get(key);
        }

        void put(String prefix, ModelInfo m) {
            vars.put(prefix, m.M());
            vars.put(prefix.toLowerCase(), decapitalize(m.M()));
            vars.put(prefix + "pkg", m.pkg());
            vars.put(prefix + "s", m.Ms());
            vars.put(prefix.toLowerCase() + "s", decapitalize(m.Ms()));
            vars.put(prefix + "path", m.path());
        }

        /** Le champ de {@code child} qui référence {@code parent} (belongsTo), choisi par {@code option} s'il y en a plusieurs. */
        static String foreignKey(ModelInfo child, String parent, String option, String flag) {
            List<String> candidates = child.refs().entrySet().stream().filter(e -> e.getValue().equals(parent)).map(Map.Entry::getKey).toList();
            if (option != null) {
                String field = option.endsWith("Id") ? option : option + "Id";
                if (!candidates.contains(field)) fail(flag + "=" + option + " : " + child.M() + " n'a pas de référence « " + field + " » vers " + parent
                        + (candidates.isEmpty() ? "." : " (candidats : " + String.join(", ", candidates) + ")."));
                return field;
            }
            if (candidates.isEmpty()) {
                fail(child.M() + " ne référence pas " + parent + " : la relation inverse s'appuie sur un champ de " + child.M()
                        + " (ex. ./hexa module:create " + child.M() + " … " + decapitalize(parent) + ":" + parent + ").");
            }
            if (candidates.size() > 1) fail(child.M() + " référence " + parent + " par plusieurs champs : préciser " + flag + "=" + String.join("|", candidates));
            return candidates.get(0);
        }

        static String auth(String role, String action) {
            return role == null ? "" : "@PreAuthorize(\"hasAuthority('" + role + ":" + action + "')\")\n    ";
        }

        /** Sous-ressource : lire A et lire B. */
        String lazyAuth() {
            List<String> roles = new ArrayList<>();
            if (a.readRole() != null) roles.add("hasAuthority('" + a.readRole() + ":read')");
            if (b.readRole() != null && !b.readRole().equals(a.readRole())) roles.add("hasAuthority('" + b.readRole() + ":read')");
            return roles.isEmpty() ? "" : "@PreAuthorize(\"" + String.join(" and ", roles) + "\")\n    ";
        }

        Path file(String module, String scope, ModelInfo m, String relative) {
            return src(root, base, m.pkg(), module, scope, relative);
        }

        String fill(String template, String... imports) {
            Set<String> all = new TreeSet<>();
            String pkg = null;
            Matcher p = Pattern.compile("(?m)^package ([\\w.{}]+);").matcher(template);
            if (p.find()) pkg = substitute(p.group(1));
            for (String i : imports) {
                String name = substitute(i);
                if (pkg != null && name.substring(0, name.lastIndexOf('.')).equals(pkg)) continue;
                all.add(name);
            }
            if (substitute(template).contains("@PreAuthorize(")) all.add("org.springframework.security.access.prepost.PreAuthorize");
            String block = all.stream().map(n -> "import " + n + ";\n").collect(Collectors.joining()) + "\n";
            return substitute(template.replaceFirst("%s\n", Matcher.quoteReplacement(block)));
        }

        String substitute(String text) {
            for (Map.Entry<String, String> v : vars.entrySet()) text = text.replace("{{" + v.getKey() + "}}", v.getValue());
            return text;
        }

        void run() throws IOException {
            Map<Path, String> files = new LinkedHashMap<>();
            String prefix = a.M() + capitalize(name);
            boolean many = !kind.equals("hasOne");
            String bResponse = b.M() + "Response";
            String type = many ? "List<" + bResponse + ">" : bResponse;

            switch (kind) {
                case "hasMany", "hasOne" -> {
                    files.put(file("application", "main", a, "controller/" + prefix + "Relation"), hasManyRelation(many));
                    files.put(file("application", "main", a, "controller/" + prefix + "Controller"), many ? hasManyController() : hasOneController());
                    if (!onDelete.equals("keep")) files.put(file("launcher", "main", a, prefix + "Configuration"), onDeleteConfiguration());
                    files.put(file("launcher", "test", a, prefix + "RelationTest"), hasManyTest(many));
                }
                case "belongsToMany" -> {
                    files.put(file("domain", "main", a, "port/spi/" + prefix + "PersistencePort"), pivotPersistencePort());
                    files.put(file("domain", "main", a, "port/api/" + prefix + "ServicePort"), pivotServicePort());
                    files.put(file("domain", "main", a, "service/" + prefix + "Service"), pivotService());
                    files.put(file("domain", "test", a, "service/" + prefix + "ServiceTest"), pivotServiceTest());
                    files.put(file("infrastructure", "main", a, "adapter/" + prefix + "Entity"), pivotEntity());
                    files.put(file("infrastructure", "main", a, "adapter/" + prefix + "SpringDataRepository"), pivotRepository());
                    files.put(file("infrastructure", "main", a, "adapter/" + prefix + "JpaAdapter"), pivotAdapter());
                    files.put(file("application", "main", a, "controller/" + prefix + "Relation"), pivotRelation());
                    files.put(file("application", "main", a, "controller/" + prefix + "Controller"), pivotController());
                    files.put(file("launcher", "main", a, prefix + "Configuration"), pivotConfiguration());
                    files.put(file("launcher", "test", a, prefix + "RelationTest"), pivotTest());
                    Path migrations = root.resolve("launcher/src/main/resources/db/migration");
                    try (Stream<Path> existing = Files.exists(migrations) ? Files.list(migrations) : Stream.empty()) {
                        if (existing.anyMatch(p -> p.getFileName().toString().endsWith("__create_" + vars.get("pivot") + ".sql"))) {
                            fail("Une migration crée déjà la table « " + vars.get("pivot") + " » — rien n'a été écrit.");
                        }
                    }
                    files.put(migrations.resolve("V" + nextMigrationVersion(migrations) + "__create_" + vars.get("pivot") + ".sql"), pivotMigration());
                }
                default -> {
                    files.put(file("application", "main", a, "controller/" + prefix + "Relation"), throughRelation());
                    files.put(file("application", "main", a, "controller/" + prefix + "Controller"), throughController());
                    files.put(file("launcher", "test", a, prefix + "RelationTest"), throughTest());
                }
            }

            List<Path> existing = files.keySet().stream().filter(Files::exists).toList();
            if (!existing.isEmpty()) {
                fail("Fichiers déjà présents, rien n'a été écrit :\n  "
                        + existing.stream().map(p -> root.relativize(p).toString()).collect(Collectors.joining("\n  ")));
            }
            for (Map.Entry<Path, String> f : files.entrySet()) {
                Files.createDirectories(f.getKey().getParent());
                Files.writeString(f.getKey(), f.getValue().replaceAll("(?m)[ \\t]+$", ""));   // hygiène (Spotless)
                System.out.println("  + " + root.relativize(f.getKey()));
            }

            if (!onDelete.equals("keep")) disableKeepTest();

            Path response = file("application", "main", a, "controller/" + a.M() + "Response");
            List<String> imports = new ArrayList<>();
            if (!b.pkg().equals(a.pkg())) imports.add(base + "." + b.pkg() + ".controller." + bResponse);
            if (many) imports.add("java.util.List");
            String doc = (many ? "les " + b.Ms() : "le " + b.M()) + " (relation " + kind + "), présent" + (many ? "s" : "")
                    + (preload ? " dans toute réponse" : " si inclus ({@code ?include=" + name + "})");
            addToResponse(response, name, type, doc, imports);
            System.out.println("  ~ " + root.relativize(response));
            updateIncludeDoc(root, base, a, name, true);

            String sub = a.path() + "/{id}/" + vars.get("namePath");
            System.out.println("\nRelation " + a.M() + "." + name + " (" + kind + " " + b.M() + ") générée :");
            System.out.println("  GET    " + a.path() + "/{id}?include=" + name + "      preload (en lot)" + (preload ? " — toujours inclus" : ""));
            System.out.println("  GET    " + sub + (many ? "?page=0&size=20     lazy, paginé" : "     lazy → 200 | 404"));
            if (kind.equals("belongsToMany")) {
                System.out.println("  PUT    " + sub + "/{" + vars.get("b") + "Id}   relier → 204 | 404 | 422");
                System.out.println("  DELETE " + sub + "/{" + vars.get("b") + "Id}   délier → 204 | 404");
                System.out.println("À la suppression d'un " + a.M() + " ou d'un " + b.M() + " : ses liens sont retirés.");
            }
            if (kind.startsWith("hasMany") && !kind.equals("hasManyThrough") || kind.equals("hasOne")) {
                System.out.println("À la suppression d'un " + a.M() + " : " + switch (onDelete) {
                    case "cascade" -> "ses " + b.Ms() + " sont supprimés aussi (--on-delete=cascade).";
                    case "restrict" -> "refusée (409) tant qu'il a des " + b.Ms() + " (--on-delete=restrict).";
                    default -> "ses " + b.Ms() + " gardent leur référence (--on-delete=keep).";
                });
            }
            System.out.println("Retirer : ./hexa relation:remove " + a.M() + " " + name + "\nEnsuite : ./hexa test");
        }

        /**
         * cascade / restrict : le test généré de B « un A supprimé reste référencé » ne vaut plus. Désactivé entre repères
         * (relation:remove le rétablit), remplacé par le test de la relation.
         */
        void disableKeepTest() throws IOException {
            Path test = file("launcher", "test", b, b.M() + "CrudTest");
            if (!Files.exists(test)) return;
            String text = Files.readString(test);
            Matcher m = Pattern.compile("(?m)^    @Test\\R(?=    void a_deleted_" + separated(a.M(), "_")
                    + "_stays_referenced_but_cannot_be_referenced_again\\(\\))").matcher(text);
            if (!m.find()) return;
            String marker = "relation-" + a.M() + "." + name;
            String block = "    // hexa:begin " + marker + "\n    @org.junit.jupiter.api.Disabled(\"" + a.M() + "." + name + " --on-delete="
                    + onDelete + " : voir " + a.M() + capitalize(name) + "RelationTest\")\n    // hexa:end " + marker + "\n";
            Files.writeString(test, text.substring(0, m.end()) + block + text.substring(m.end()));
            System.out.println("  ~ " + root.relativize(test) + "  (test « " + a.M() + " supprimé reste référencé » désactivé)");
        }

        // --- hasMany / hasOne -------------------------------------------------------------------

        String hasManyRelation(boolean many) {
            String value = many ? "List<{{B}}Response>" : "{{B}}Response";
            String pick = many ? "m -> byOwner.getOrDefault(m.id(), List.of())"
                    : "m -> byOwner.containsKey(m.id()) ? byOwner.get(m.id()).get(0) : null";
            return fill("""
                    package {{BASE}}.{{Apkg}}.controller;

                    %s
                    /** Relation {{kind}} (générée) : {{what}} de chaque {{A}} ({{B}}.{{fk}}), {@code ?include={{name}}}, en une requête. */
                    @Component
                    class {{A}}{{Name}}Relation implements Relation<{{A}}> {

                        private final {{B}}ServicePort {{bs}};
                        private final ObjectProvider<{{B}}Includes> {{b}}Includes;

                        {{A}}{{Name}}Relation({{B}}ServicePort {{bs}}, ObjectProvider<{{B}}Includes> {{b}}Includes) {
                            this.{{bs}} = {{bs}};
                            this.{{b}}Includes = {{b}}Includes;
                        }

                        @Override
                        public String name() {
                            return "{{name}}";
                        }
                    {{preloaded}}
                        @Override
                        {{readAuth}}public Map<UUID, VALUE> load(List<{{A}}> models, Include nested) {
                            List<{{B}}Response> all = {{b}}Includes.getObject().render({{bs}}.listBy{{FkRel}}(Includes.ids(models, {{A}}::id)), nested);
                            Map<UUID, List<{{B}}Response>> byOwner = Includes.groupBy(all, {{B}}Response::{{fk}});
                            return Includes.perModel(models, {{A}}::id, PICK);
                        }
                    }
                    """.replace("VALUE", value).replace("PICK", pick).replace("{{kind}}", kind)
                            .replace("{{what}}", many ? "les {{Bs}}" : "le {{B}}"),
                    "{{BASE}}.common.controller.Include", "{{BASE}}.common.controller.Includes", "{{BASE}}.common.controller.Relation",
                    "{{BASE}}.{{Apkg}}.model.{{A}}", "{{BASE}}.{{Bpkg}}.port.api.{{B}}ServicePort",
                    "{{BASE}}.{{Bpkg}}.controller.{{B}}Includes", "{{BASE}}.{{Bpkg}}.controller.{{B}}Response",
                    "org.springframework.beans.factory.ObjectProvider", "org.springframework.stereotype.Component",
                    "java.util.List", "java.util.Map", "java.util.UUID");
        }

        static final String LAZY_HEADER = """
                package {{BASE}}.{{Apkg}}.controller;

                %s
                // Généré (./hexa relation:add). La Javadoc de ce fichier est la documentation publique de l'API (/docs).
                """;

        String hasManyController() {
            return fill(LAZY_HEADER + """
                    /**
                     * Les {{Bs}} d'un {{A}}.
                     *
                     * Sous-ressource de la relation {@code {{name}}} : les {{Bs}} rattachés à un {{A}}, page par page.
                     */
                    @RestController
                    @RequestMapping("{{Apath}}/{id}/{{namePath}}")
                    public class {{A}}{{Name}}Controller {

                        private final {{A}}ServicePort {{as}};
                        private final {{B}}ServicePort {{bs}};
                        private final {{B}}Includes {{b}}Includes;

                        public {{A}}{{Name}}Controller({{A}}ServicePort {{as}}, {{B}}ServicePort {{bs}}, {{B}}Includes {{b}}Includes) {
                            this.{{as}} = {{as}};
                            this.{{bs}} = {{bs}};
                            this.{{b}}Includes = {{b}}Includes;
                        }

                        /**
                         * Lister les {{Bs}} d'un {{A}}, page par page.
                         *
                         * Du plus ancien au plus récent.
                         *
                         * @param id      identifiant du {{A}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                         * @param page    numéro de page, à partir de 0. Ex. {@code 0}
                         * @param size    taille de page, de 1 à 100. Ex. {@code 20}
                         * @param include relations des {{Bs}} à inclure, comme pour {@code GET {{Bpath}}/{id}}
                         * @return la page demandée
                         * @throws NotFoundException aucun {{A}} avec cet identifiant
                         */
                        @GetMapping
                        {{lazyAuth}}public PageResponse<{{B}}Response> list{{A}}{{Name}}(@PathVariable UUID id,
                                                                            @RequestParam(defaultValue = "0") int page,
                                                                            @RequestParam(defaultValue = "20") int size,
                                                                            @RequestParam(required = false) String include)
                                throws NotFoundException {
                            {{as}}.get(id);
                            Page<{{B}}> result = {{bs}}.listBy{{FkRel}}(List.of(id), PageQuery.of(page, size));
                            return PageResponse.of(result, {{b}}Includes.render(result.items(), Include.parse(include)));
                        }
                    }
                    """, lazyImports("{{BASE}}.common.controller.PageResponse", "{{BASE}}.common.model.Page",
                    "{{BASE}}.common.model.PageQuery", "{{BASE}}.{{Bpkg}}.model.{{B}}", "java.util.List",
                    "org.springframework.web.bind.annotation.RequestParam"));
        }

        String hasOneController() {
            return fill(LAZY_HEADER + """
                    /**
                     * Le {{B}} d'un {{A}}.
                     *
                     * Sous-ressource de la relation {@code {{name}}}.
                     */
                    @RestController
                    @RequestMapping("{{Apath}}/{id}/{{namePath}}")
                    public class {{A}}{{Name}}Controller {

                        private final {{A}}ServicePort {{as}};
                        private final {{B}}ServicePort {{bs}};
                        private final {{B}}Includes {{b}}Includes;

                        public {{A}}{{Name}}Controller({{A}}ServicePort {{as}}, {{B}}ServicePort {{bs}}, {{B}}Includes {{b}}Includes) {
                            this.{{as}} = {{as}};
                            this.{{bs}} = {{bs}};
                            this.{{b}}Includes = {{b}}Includes;
                        }

                        /**
                         * Lire le {{B}} d'un {{A}}.
                         *
                         * @param id      identifiant du {{A}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                         * @param include relations du {{B}} à inclure, comme pour {@code GET {{Bpath}}/{id}}
                         * @return le {{B}}
                         * @throws NotFoundException aucun {{A}} avec cet identifiant, ou il n'a pas de {{B}}
                         */
                        @GetMapping
                        {{lazyAuth}}public {{B}}Response get{{A}}{{Name}}(@PathVariable UUID id, @RequestParam(required = false) String include)
                                throws NotFoundException {
                            {{as}}.get(id);
                            List<{{B}}> found = {{bs}}.listBy{{FkRel}}(List.of(id), PageQuery.of(0, 1)).items();
                            if (found.isEmpty()) throw new NotFoundException("{{B}} of {{A}}", id);
                            return {{b}}Includes.render(found.get(0), Include.parse(include));
                        }
                    }
                    """, lazyImports("{{BASE}}.common.model.PageQuery", "{{BASE}}.{{Bpkg}}.model.{{B}}", "java.util.List",
                    "org.springframework.web.bind.annotation.RequestParam"));
        }

        String[] lazyImports(String... more) {
            List<String> all = new ArrayList<>(List.of("{{BASE}}.common.controller.Include", "{{BASE}}.common.exception.NotFoundException",
                    "{{BASE}}.{{Apkg}}.port.api.{{A}}ServicePort", "{{BASE}}.{{Bpkg}}.port.api.{{B}}ServicePort",
                    "{{BASE}}.{{Bpkg}}.controller.{{B}}Includes", "{{BASE}}.{{Bpkg}}.controller.{{B}}Response",
                    "org.springframework.web.bind.annotation.GetMapping", "org.springframework.web.bind.annotation.PathVariable",
                    "org.springframework.web.bind.annotation.RequestMapping", "org.springframework.web.bind.annotation.RestController",
                    "java.util.UUID"));
            all.addAll(List.of(more));
            return all.toArray(String[]::new);
        }

        String onDeleteConfiguration() {
            String rule = onDelete.equals("cascade")
                    ? "OnDelete.cascade(\"{{A}}\", id -> {{bs}}.listBy{{FkRel}}(List.of(id)).stream().map({{B}}::id).toList(), {{bs}}::delete)"
                    : "OnDelete.restrict(\"{{A}}\", \"{{name}}\", id -> !{{bs}}.listBy{{FkRel}}(List.of(id), PageQuery.of(0, 1)).items().isEmpty())";
            List<String> imports = new ArrayList<>(List.of("{{BASE}}.common.model.OnDelete", "{{BASE}}.{{Bpkg}}.port.api.{{B}}ServicePort",
                    "org.springframework.context.annotation.Bean", "org.springframework.context.annotation.Configuration", "java.util.List"));
            imports.add(onDelete.equals("cascade") ? "{{BASE}}.{{Bpkg}}.model.{{B}}" : "{{BASE}}.common.model.PageQuery");
            return fill("""
                    package {{BASE}}.{{Apkg}};

                    %s
                    /** Relation {{A}}.{{name}} (générée) : ce que devient un {{A}} supprimé qui a des {{Bs}}. */
                    @Configuration
                    public class {{A}}{{Name}}Configuration {

                        /** {{doc}} */
                        @Bean
                        OnDelete {{a}}{{Name}}OnDelete({{B}}ServicePort {{bs}}) {
                            return RULE;
                        }
                    }
                    """.replace("RULE", rule).replace("{{doc}}", onDelete.equals("cascade")
                    ? "Supprimer un {{A}} supprime aussi ses {{Bs}} (--on-delete=cascade)."
                    : "Supprimer un {{A}} qui a encore des {{Bs}} est refusé : 409 (--on-delete=restrict)."), imports.toArray(String[]::new));
        }

        String hasManyTest(boolean many) {
            String check = many ? """
                            Reply lazy = get({{A}}CrudTest.PATH + "/" + ownerId + "/{{namePath}}");
                            assertThat(lazy.status()).as(lazy.raw().body()).isEqualTo(200);
                            assertThat(lazy.body().at("/items/0/id").asString()).isEqualTo(childId);
                            Reply eager = get({{A}}CrudTest.PATH + "/" + ownerId + "?include={{name}}");
                            assertThat(eager.body().at("/{{name}}/0/id").asString()).as(eager.raw().body()).isEqualTo(childId);
                    """ : """
                            Reply lazy = get({{A}}CrudTest.PATH + "/" + ownerId + "/{{namePath}}");
                            assertThat(lazy.status()).as(lazy.raw().body()).isEqualTo(200);
                            assertThat(lazy.body().at("/id").asString()).isEqualTo(childId);
                            Reply eager = get({{A}}CrudTest.PATH + "/" + ownerId + "?include={{name}}");
                            assertThat(eager.body().at("/{{name}}/id").asString()).as(eager.raw().body()).isEqualTo(childId);
                    """;
            String before = many ? "" : """
                            assertThat(get({{A}}CrudTest.PATH + "/" + ownerId + "/{{namePath}}").status()).isEqualTo(404);
                    """;
            String deletion = switch (onDelete) {
                case "cascade" -> """
                            assertThat(send("DELETE", {{A}}CrudTest.PATH + "/" + ownerId, null).status()).isEqualTo(204);
                            assertThat(get({{B}}CrudTest.PATH + "/" + childId).status()).as("supprimé en cascade").isEqualTo(404);
                    """;
                case "restrict" -> """
                            assertThat(send("DELETE", {{A}}CrudTest.PATH + "/" + ownerId, null).status()).as("refusé").isEqualTo(409);
                            assertThat(send("DELETE", {{B}}CrudTest.PATH + "/" + childId, null).status()).isEqualTo(204);
                            assertThat(send("DELETE", {{A}}CrudTest.PATH + "/" + ownerId, null).status()).isEqualTo(204);
                    """;
                default -> """
                            assertThat(send("DELETE", {{A}}CrudTest.PATH + "/" + ownerId, null).status()).isEqualTo(204);
                            assertThat(get({{B}}CrudTest.PATH + "/" + childId).status()).as("gardé").isEqualTo(200);
                    """;
            };
            return fill("""
                    package {{BASE}}.{{Apkg}};

                    %s
                    import static org.assertj.core.api.Assertions.assertThat;

                    /** Relation {{A}}.{{name}} ({{kind}} {{B}}, générée) : preload, sous-ressource et suppression. */
                    class {{A}}{{Name}}RelationTest extends FunctionalTest {

                        @Test
                        void the_{{nameSnake}}_are_loaded_in_both_ways() throws Exception {
                            String ownerId = {{A}}CrudTest.createOne(this);
                    BEFORE        String childId = {{B}}CrudTest.createOne(this, "{{fk}}", ownerId);

                    CHECK        assertThat(get({{A}}CrudTest.PATH + "?size=100&include={{name}}").status()).isEqualTo(200);
                            assertThat(get({{A}}CrudTest.PATH + "/" + UUID.randomUUID() + "/{{namePath}}").status()).isEqualTo(404);
                        }

                        @Test
                        void deleting_the_{{aSnake}}_applies_the_rule() throws Exception {
                            String ownerId = {{A}}CrudTest.createOne(this);
                            String childId = {{B}}CrudTest.createOne(this, "{{fk}}", ownerId);

                    DELETION    }
                    }
                    """.replace("BEFORE", before).replace("CHECK", check).replace("DELETION", deletion)
                            .replace("{{kind}}", kind).replace("{{aSnake}}", separated(a.M(), "_")),
                    "{{BASE}}.FunctionalTest", "{{BASE}}.{{Apkg}}.{{A}}CrudTest", "{{BASE}}.{{Bpkg}}.{{B}}CrudTest",
                    "org.junit.jupiter.api.Test", "java.util.UUID");
        }

        // --- belongsToMany : table de liaison -----------------------------------------------------

        String pivotMigration() {
            return substitute("""
                    -- Relation {{A}}.{{name}} ↔ {{B}} (générée, ./hexa relation:add). Table de liaison (ADR-0012) : un lien = une
                    -- ligne, retirée au detach ou à la suppression de l'un des deux. Une migration appliquée ne se modifie plus.
                    CREATE TABLE "{{pivot}}" (
                        "{{aCol}}" ${uuid} NOT NULL REFERENCES "%s" ("id"),
                        "{{bCol}}" ${uuid} NOT NULL REFERENCES "%s" ("id"),
                        "created_at" ${instant},
                        PRIMARY KEY ("{{aCol}}", "{{bCol}}")
                    );
                    CREATE INDEX "idx_{{pivot}}_{{bCol}}" ON "{{pivot}}" ("{{bCol}}");
                    """.formatted(a.table(), b.table()));
        }

        String pivotPersistencePort() {
            return fill("""
                    package {{BASE}}.{{Apkg}}.port.spi;

                    %s
                    /** Port SPI (généré) : les liens {{A}} ↔ {{B}} de la relation {{name}} (table de liaison {@code {{pivot}}}). */
                    public interface {{A}}{{Name}}PersistencePort {

                        /** Un lien. */
                        record Link(UUID {{a}}Id, UUID {{b}}Id) {}

                        boolean exists(UUID {{a}}Id, UUID {{b}}Id);

                        void attach(UUID {{a}}Id, UUID {{b}}Id);

                        void detach(UUID {{a}}Id, UUID {{b}}Id);

                        /** Les liens de ces {{As}}, du plus ancien au plus récent. */
                        List<Link> findBy{{A}}IdIn(Collection<UUID> {{a}}Ids);

                        /** Les {@code {{b}}Id} d'un {{A}}, page par page, du plus ancien lien au plus récent. */
                        Page<UUID> find{{B}}Ids(UUID {{a}}Id, PageQuery query);

                        void deleteBy{{A}}Id(UUID {{a}}Id);

                        void deleteBy{{B}}Id(UUID {{b}}Id);
                    }
                    """, "{{BASE}}.common.model.Page", "{{BASE}}.common.model.PageQuery", "java.util.Collection", "java.util.List", "java.util.UUID");
        }

        String pivotServicePort() {
            return fill("""
                    package {{BASE}}.{{Apkg}}.port.api;

                    %s
                    /** Port API (généré) : la relation {{name}}, plusieurs à plusieurs, entre {{A}} et {{B}}. */
                    public interface {{A}}{{Name}}ServicePort {

                        /** Relie un {{B}} au {{A}} (sans effet s'il l'est déjà). {{A}} inconnu → 404, {{B}} inconnu → 422. */
                        void attach(UUID {{a}}Id, UUID {{b}}Id);

                        /** Retire le lien (sans effet s'il n'existe pas). {{A}} inconnu → 404. */
                        void detach(UUID {{a}}Id, UUID {{b}}Id);

                        /** Les {{Bs}} de ces {{As}}, en lot (clé : identifiant du {{A}}) : preload. */
                        Map<UUID, List<{{B}}>> {{name}}Of(Collection<UUID> {{a}}Ids);

                        /** Les {{Bs}} d'un {{A}}, page par page. {{A}} inconnu → 404. */
                        Page<{{B}}> {{name}}Of(UUID {{a}}Id, PageQuery query);

                        /** Retire tous les liens d'un {{A}} (à sa suppression). */
                        void forget{{A}}(UUID {{a}}Id);

                        /** Retire tous les liens d'un {{B}} (à sa suppression). */
                        void forget{{B}}(UUID {{b}}Id);
                    }
                    """, "{{BASE}}.common.model.Page", "{{BASE}}.common.model.PageQuery", "{{BASE}}.{{Bpkg}}.model.{{B}}",
                    "java.util.Collection", "java.util.List", "java.util.Map", "java.util.UUID");
        }

        String pivotService() {
            return fill("""
                    package {{BASE}}.{{Apkg}}.service;

                    %s
                    /** La relation {{name}} entre {{A}} et {{B}} (générée) : implémente le port API, s'appuie sur les ports SPI. */
                    public final class {{A}}{{Name}}Service implements {{A}}{{Name}}ServicePort {

                        private final {{A}}{{Name}}PersistencePort links;
                        private final {{A}}PersistencePort {{as}};
                        private final {{B}}PersistencePort {{bs}};

                        public {{A}}{{Name}}Service({{A}}{{Name}}PersistencePort links, {{A}}PersistencePort {{as}}, {{B}}PersistencePort {{bs}}) {
                            this.links = links;
                            this.{{as}} = {{as}};
                            this.{{bs}} = {{bs}};
                        }

                        @Override
                        public void attach(UUID {{a}}Id, UUID {{b}}Id) {
                            if (!{{as}}.existsById({{a}}Id)) throw new NotFoundException("{{A}}", {{a}}Id);
                            if (!{{bs}}.existsById({{b}}Id)) throw new BusinessRuleException("{{B}} " + {{b}}Id + " does not exist");
                            if (!links.exists({{a}}Id, {{b}}Id)) links.attach({{a}}Id, {{b}}Id);
                        }

                        @Override
                        public void detach(UUID {{a}}Id, UUID {{b}}Id) {
                            if (!{{as}}.existsById({{a}}Id)) throw new NotFoundException("{{A}}", {{a}}Id);
                            links.detach({{a}}Id, {{b}}Id);
                        }

                        @Override
                        public Map<UUID, List<{{B}}>> {{name}}Of(Collection<UUID> {{a}}Ids) {
                            if ({{a}}Ids.isEmpty()) return Map.of();
                            List<Link> found = links.findBy{{A}}IdIn({{a}}Ids);
                            Map<UUID, {{B}}> byId = byId(found.stream().map(Link::{{b}}Id).distinct().toList());
                            Map<UUID, List<{{B}}>> result = new HashMap<>();
                            for (Link link : found) {
                                {{B}} target = byId.get(link.{{b}}Id());
                                if (target != null) result.computeIfAbsent(link.{{a}}Id(), k -> new ArrayList<>()).add(target);
                            }
                            return result;
                        }

                        @Override
                        public Page<{{B}}> {{name}}Of(UUID {{a}}Id, PageQuery query) {
                            if (!{{as}}.existsById({{a}}Id)) throw new NotFoundException("{{A}}", {{a}}Id);
                            Page<UUID> ids = links.find{{B}}Ids({{a}}Id, query);
                            Map<UUID, {{B}}> byId = byId(ids.items());
                            return new Page<>(ids.items().stream().map(byId::get).filter(Objects::nonNull).toList(),
                                    ids.page(), ids.size(), ids.totalElements());
                        }

                        @Override
                        public void forget{{A}}(UUID {{a}}Id) {
                            links.deleteBy{{A}}Id({{a}}Id);
                        }

                        @Override
                        public void forget{{B}}(UUID {{b}}Id) {
                            links.deleteBy{{B}}Id({{b}}Id);
                        }

                        private Map<UUID, {{B}}> byId(List<UUID> ids) {
                            Map<UUID, {{B}}> map = new HashMap<>();
                            if (!ids.isEmpty()) {{bs}}.findAllByIds(ids).forEach(target -> map.put(target.id(), target));
                            return map;
                        }
                    }
                    """, "{{BASE}}.common.exception.BusinessRuleException", "{{BASE}}.common.exception.NotFoundException",
                    "{{BASE}}.common.model.Page", "{{BASE}}.common.model.PageQuery", "{{BASE}}.{{Apkg}}.port.api.{{A}}{{Name}}ServicePort",
                    "{{BASE}}.{{Apkg}}.port.spi.{{A}}{{Name}}PersistencePort", "{{BASE}}.{{Apkg}}.port.spi.{{A}}{{Name}}PersistencePort.Link",
                    "{{BASE}}.{{Apkg}}.port.spi.{{A}}PersistencePort", "{{BASE}}.{{Bpkg}}.port.spi.{{B}}PersistencePort",
                    "{{BASE}}.{{Bpkg}}.model.{{B}}", "java.util.ArrayList", "java.util.Collection", "java.util.HashMap",
                    "java.util.List", "java.util.Map", "java.util.Objects", "java.util.UUID");
        }

        /** Arguments d'un {@code new B(UUID.randomUUID(), …)} valide, lus dans l'en-tête du record B. */
        String bSamples(Set<String> imports) throws IOException {
            String source = Files.readString(file("domain", "main", b, "model/" + b.M()));
            Matcher header = Pattern.compile("public record " + b.M() + "\\(UUID id,([^)]*)\\)").matcher(source);
            if (!header.find()) fail("En-tête du record " + b.M() + " introuvable (modifié à la main ?).");
            List<String> samples = new ArrayList<>();
            for (String component : header.group(1).split(",")) {
                if (component.trim().equals("Long version") || component.trim().equals("Audit audit")) continue;   // null (nouveau)
                String type = component.trim().split("\\s+")[0];
                Type t = TYPES.get(type);
                Path enumFile = file("domain", "main", b, "model/" + type);
                if (t == null && Files.exists(enumFile)) {   // énumération de B : sa première valeur
                    Matcher first = Pattern.compile("enum " + type + " \\{\\s*(\\w+)").matcher(Files.readString(enumFile));
                    if (!first.find()) fail(enumFile + " : valeurs introuvables (modifié à la main ?).");
                    imports.add("{{BASE}}." + b.pkg() + ".model." + type);
                    samples.add(type + "." + first.group(1));
                    continue;
                }
                if (t == null) fail(b.M() + " : type « " + type + " » non pris en charge par le test généré — à écrire à la main.");
                if (t.importName() != null) imports.add(t.importName());
                samples.add(type.equals("UUID") ? "UUID.randomUUID()" : t.javaSample());
            }
            return String.join(", ", samples);
        }

        String pivotServiceTest() throws IOException {
            Set<String> imports = new TreeSet<>(List.of("{{BASE}}.common.exception.BusinessRuleException",
                    "{{BASE}}.common.exception.NotFoundException", "{{BASE}}.common.fake.InMemoryCrudPersistence",
                    "{{BASE}}.common.model.Page", "{{BASE}}.common.model.PageQuery",
                    "{{BASE}}.{{Apkg}}.fake.InMemory{{A}}Persistence", "{{BASE}}.{{Bpkg}}.fake.InMemory{{B}}Persistence",
                    "{{BASE}}.{{Bpkg}}.model.{{B}}", "{{BASE}}.{{Apkg}}.port.spi.{{A}}{{Name}}PersistencePort",
                    "org.junit.jupiter.api.Test", "java.util.ArrayList", "java.util.Collection", "java.util.List", "java.util.UUID"));
            String samples = bSamples(imports);
            return fill("""
                    package {{BASE}}.{{Apkg}}.service;

                    %s
                    import static org.assertj.core.api.Assertions.assertThat;
                    import static org.assertj.core.api.Assertions.assertThatThrownBy;

                    /** Tests unitaires de {{A}}{{Name}}Service (générés) : liens en mémoire, sans Spring. */
                    class {{A}}{{Name}}ServiceTest {

                        /** Table de liaison en mémoire. */
                        static class InMemoryLinks implements {{A}}{{Name}}PersistencePort {
                            final List<Link> links = new ArrayList<>();

                            public boolean exists(UUID {{a}}Id, UUID {{b}}Id) {
                                return links.contains(new Link({{a}}Id, {{b}}Id));
                            }

                            public void attach(UUID {{a}}Id, UUID {{b}}Id) {
                                links.add(new Link({{a}}Id, {{b}}Id));
                            }

                            public void detach(UUID {{a}}Id, UUID {{b}}Id) {
                                links.remove(new Link({{a}}Id, {{b}}Id));
                            }

                            public List<Link> findBy{{A}}IdIn(Collection<UUID> {{a}}Ids) {
                                return links.stream().filter(l -> {{a}}Ids.contains(l.{{a}}Id())).toList();
                            }

                            public Page<UUID> find{{B}}Ids(UUID {{a}}Id, PageQuery query) {
                                return InMemoryCrudPersistence.page(links.stream().filter(l -> l.{{a}}Id().equals({{a}}Id)).map(Link::{{b}}Id).toList(), query);
                            }

                            public void deleteBy{{A}}Id(UUID {{a}}Id) {
                                links.removeIf(l -> l.{{a}}Id().equals({{a}}Id));
                            }

                            public void deleteBy{{B}}Id(UUID {{b}}Id) {
                                links.removeIf(l -> l.{{b}}Id().equals({{b}}Id));
                            }
                        }

                        private final UUID {{a}}Id = UUID.randomUUID();
                        private final InMemoryLinks links = new InMemoryLinks();
                        private final InMemory{{B}}Persistence {{bs}} = new InMemory{{B}}Persistence();
                        private final {{A}}{{Name}}Service service =
                                new {{A}}{{Name}}Service(links, new InMemory{{A}}Persistence().knowing({{a}}Id), {{bs}});

                        private {{B}} new{{B}}() {
                            return {{bs}}.save(new {{B}}(UUID.randomUUID(), SAMPLES, null, null));
                        }

                        @Test
                        void attach_links_once_and_both_reads_see_it() {
                            {{B}} target = new{{B}}();

                            service.attach({{a}}Id, target.id());
                            service.attach({{a}}Id, target.id());

                            assertThat(links.links).hasSize(1);
                            assertThat(service.{{name}}Of({{a}}Id, PageQuery.of(0, 10)).items()).containsExactly(target);
                            assertThat(service.{{name}}Of(List.of({{a}}Id))).containsEntry({{a}}Id, List.of(target));
                        }

                        @Test
                        void detach_and_forget_remove_links() {
                            {{B}} first = new{{B}}();
                            {{B}} second = new{{B}}();
                            service.attach({{a}}Id, first.id());
                            service.attach({{a}}Id, second.id());

                            service.detach({{a}}Id, first.id());
                            assertThat(service.{{name}}Of({{a}}Id, PageQuery.of(0, 10)).items()).containsExactly(second);

                            service.forget{{B}}(second.id());
                            assertThat(service.{{name}}Of(List.of({{a}}Id))).isEmpty();
                        }

                        @Test
                        void an_unknown_{{aSnake}}_is_not_found_and_an_unknown_{{bSnake}}_is_refused() {
                            assertThatThrownBy(() -> service.attach(UUID.randomUUID(), new{{B}}().id())).isInstanceOf(NotFoundException.class);
                            assertThatThrownBy(() -> service.attach({{a}}Id, UUID.randomUUID())).isInstanceOf(BusinessRuleException.class);
                            assertThatThrownBy(() -> service.{{name}}Of(UUID.randomUUID(), PageQuery.of(0, 10))).isInstanceOf(NotFoundException.class);
                        }
                    }
                    """.replace("SAMPLES", samples).replace("{{aSnake}}", separated(a.M(), "_")).replace("{{bSnake}}", separated(b.M(), "_")),
                    imports.toArray(String[]::new));
        }

        String pivotEntity() {
            return fill("""
                    package {{BASE}}.{{Apkg}}.adapter;

                    %s
                    /**
                     * Un lien {{A}} ↔ {{B}} (entité JPA générée) : table de liaison {@code {{pivot}}}. Pas de suppression logique :
                     * un lien retiré disparaît (ADR-0012). Ne sort jamais d'infrastructure.
                     */
                    @Entity
                    @Table(name = "{{pivot}}")
                    @IdClass({{A}}{{Name}}Entity.Key.class)
                    class {{A}}{{Name}}Entity {

                        /** Clé composée. */
                        record Key(UUID {{a}}Id, UUID {{b}}Id) implements Serializable {}

                        @Id
                        @Column(name = "{{aCol}}")
                        private UUID {{a}}Id;

                        @Id
                        @Column(name = "{{bCol}}")
                        private UUID {{b}}Id;

                        @CreationTimestamp
                        @Column(name = "created_at", updatable = false)
                        private Instant createdAt;

                        protected {{A}}{{Name}}Entity() {
                            // requis par JPA
                        }

                        {{A}}{{Name}}Entity(UUID {{a}}Id, UUID {{b}}Id) {
                            this.{{a}}Id = {{a}}Id;
                            this.{{b}}Id = {{b}}Id;
                        }

                        UUID {{a}}Id() {
                            return {{a}}Id;
                        }

                        UUID {{b}}Id() {
                            return {{b}}Id;
                        }
                    }
                    """, "jakarta.persistence.Column", "jakarta.persistence.Entity", "jakarta.persistence.Id", "jakarta.persistence.IdClass",
                    "jakarta.persistence.Table", "org.hibernate.annotations.CreationTimestamp", "java.io.Serializable",
                    "java.time.Instant", "java.util.UUID");
        }

        String pivotRepository() {
            return fill("""
                    package {{BASE}}.{{Apkg}}.adapter;

                    %s
                    /** Repository Spring Data de la table de liaison {@code {{pivot}}} (généré). */
                    interface {{A}}{{Name}}SpringDataRepository extends JpaRepository<{{A}}{{Name}}Entity, {{A}}{{Name}}Entity.Key> {

                        List<{{A}}{{Name}}Entity> findBy{{A}}IdInOrderByCreatedAtAsc(Collection<UUID> {{a}}Ids);

                        Page<{{A}}{{Name}}Entity> findBy{{A}}Id(UUID {{a}}Id, Pageable pageable);

                        void deleteBy{{A}}Id(UUID {{a}}Id);

                        void deleteBy{{B}}Id(UUID {{b}}Id);
                    }
                    """, "org.springframework.data.domain.Page", "org.springframework.data.domain.Pageable",
                    "org.springframework.data.jpa.repository.JpaRepository", "java.util.Collection", "java.util.List", "java.util.UUID");
        }

        String pivotAdapter() {
            return fill("""
                    package {{BASE}}.{{Apkg}}.adapter;

                    %s
                    /** Adaptateur JPA de la table de liaison {@code {{pivot}}} (généré). */
                    @Repository
                    class {{A}}{{Name}}JpaAdapter implements {{A}}{{Name}}PersistencePort {

                        private final {{A}}{{Name}}SpringDataRepository repository;

                        {{A}}{{Name}}JpaAdapter({{A}}{{Name}}SpringDataRepository repository) {
                            this.repository = repository;
                        }

                        @Override
                        public boolean exists(UUID {{a}}Id, UUID {{b}}Id) {
                            return repository.existsById(new {{A}}{{Name}}Entity.Key({{a}}Id, {{b}}Id));
                        }

                        @Override
                        public void attach(UUID {{a}}Id, UUID {{b}}Id) {
                            repository.save(new {{A}}{{Name}}Entity({{a}}Id, {{b}}Id));
                        }

                        @Override
                        @Transactional
                        public void detach(UUID {{a}}Id, UUID {{b}}Id) {
                            repository.deleteById(new {{A}}{{Name}}Entity.Key({{a}}Id, {{b}}Id));
                        }

                        @Override
                        public List<Link> findBy{{A}}IdIn(Collection<UUID> {{a}}Ids) {
                            return repository.findBy{{A}}IdInOrderByCreatedAtAsc({{a}}Ids).stream()
                                    .map(e -> new Link(e.{{a}}Id(), e.{{b}}Id())).toList();
                        }

                        @Override
                        public Page<UUID> find{{B}}Ids(UUID {{a}}Id, PageQuery query) {
                            var result = repository.findBy{{A}}Id({{a}}Id, PageRequest.of(query.page(), query.size(), Sort.by("createdAt", "{{b}}Id")));
                            return new Page<>(result.map({{A}}{{Name}}Entity::{{b}}Id).getContent(), query.page(), query.size(), result.getTotalElements());
                        }

                        @Override
                        @Transactional
                        public void deleteBy{{A}}Id(UUID {{a}}Id) {
                            repository.deleteBy{{A}}Id({{a}}Id);
                        }

                        @Override
                        @Transactional
                        public void deleteBy{{B}}Id(UUID {{b}}Id) {
                            repository.deleteBy{{B}}Id({{b}}Id);
                        }
                    }
                    """, "{{BASE}}.common.model.Page", "{{BASE}}.common.model.PageQuery",
                    "{{BASE}}.{{Apkg}}.port.spi.{{A}}{{Name}}PersistencePort", "org.springframework.data.domain.PageRequest",
                    "org.springframework.data.domain.Sort", "org.springframework.stereotype.Repository",
                    "org.springframework.transaction.annotation.Transactional", "java.util.Collection", "java.util.List", "java.util.UUID");
        }

        String pivotRelation() {
            return fill("""
                    package {{BASE}}.{{Apkg}}.controller;

                    %s
                    /** Relation belongsToMany (générée) : les {{Bs}} de chaque {{A}}, {@code ?include={{name}}}, en une requête. */
                    @Component
                    class {{A}}{{Name}}Relation implements Relation<{{A}}> {

                        private final {{A}}{{Name}}ServicePort links;
                        private final ObjectProvider<{{B}}Includes> {{b}}Includes;

                        {{A}}{{Name}}Relation({{A}}{{Name}}ServicePort links, ObjectProvider<{{B}}Includes> {{b}}Includes) {
                            this.links = links;
                            this.{{b}}Includes = {{b}}Includes;
                        }

                        @Override
                        public String name() {
                            return "{{name}}";
                        }
                    {{preloaded}}
                        @Override
                        {{readAuth}}public Map<UUID, List<{{B}}Response>> load(List<{{A}}> models, Include nested) {
                            Map<UUID, List<{{B}}>> byOwner = links.{{name}}Of(Includes.ids(models, {{A}}::id));
                            List<{{B}}> all = byOwner.values().stream().flatMap(List::stream).distinct().toList();
                            Map<UUID, {{B}}Response> rendered = Includes.byKey({{b}}Includes.getObject().render(all, nested), {{B}}Response::id);
                            return Includes.perModel(models, {{A}}::id,
                                    m -> byOwner.getOrDefault(m.id(), List.of()).stream().map(t -> rendered.get(t.id())).toList());
                        }
                    }
                    """, "{{BASE}}.common.controller.Include", "{{BASE}}.common.controller.Includes", "{{BASE}}.common.controller.Relation",
                    "{{BASE}}.{{Apkg}}.model.{{A}}", "{{BASE}}.{{Apkg}}.port.api.{{A}}{{Name}}ServicePort", "{{BASE}}.{{Bpkg}}.model.{{B}}",
                    "{{BASE}}.{{Bpkg}}.controller.{{B}}Includes", "{{BASE}}.{{Bpkg}}.controller.{{B}}Response",
                    "org.springframework.beans.factory.ObjectProvider", "org.springframework.stereotype.Component",
                    "java.util.List", "java.util.Map", "java.util.UUID");
        }

        String pivotController() {
            return fill(LAZY_HEADER + """
                    /**
                     * Les {{Bs}} d'un {{A}}.
                     *
                     * Relation plusieurs à plusieurs {@code {{name}}} : lister, relier et délier. Un lien disparaît aussi quand
                     * le {{A}} ou le {{B}} est supprimé.
                     */
                    @RestController
                    @RequestMapping("{{Apath}}/{id}/{{namePath}}")
                    public class {{A}}{{Name}}Controller {

                        private final {{A}}{{Name}}ServicePort links;
                        private final {{B}}Includes {{b}}Includes;

                        public {{A}}{{Name}}Controller({{A}}{{Name}}ServicePort links, {{B}}Includes {{b}}Includes) {
                            this.links = links;
                            this.{{b}}Includes = {{b}}Includes;
                        }

                        /**
                         * Lister les {{Bs}} d'un {{A}}, page par page.
                         *
                         * Du plus ancien lien au plus récent.
                         *
                         * @param id      identifiant du {{A}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                         * @param page    numéro de page, à partir de 0. Ex. {@code 0}
                         * @param size    taille de page, de 1 à 100. Ex. {@code 20}
                         * @param include relations des {{Bs}} à inclure, comme pour {@code GET {{Bpath}}/{id}}
                         * @return la page demandée
                         * @throws NotFoundException aucun {{A}} avec cet identifiant
                         */
                        @GetMapping
                        {{lazyAuth}}public PageResponse<{{B}}Response> list{{A}}{{Name}}(@PathVariable UUID id,
                                                                            @RequestParam(defaultValue = "0") int page,
                                                                            @RequestParam(defaultValue = "20") int size,
                                                                            @RequestParam(required = false) String include)
                                throws NotFoundException {
                            Page<{{B}}> result = links.{{name}}Of(id, PageQuery.of(page, size));
                            return PageResponse.of(result, {{b}}Includes.render(result.items(), Include.parse(include)));
                        }

                        /**
                         * Relier un {{B}} à un {{A}}.
                         *
                         * Sans effet s'ils sont déjà reliés.
                         *
                         * @param id      identifiant du {{A}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                         * @param {{b}}Id identifiant du {{B}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                         * @return le lien existe
                         * @throws NotFoundException aucun {{A}} avec cet identifiant
                         * @throws BusinessRuleException aucun {{B}} avec cet identifiant
                         */
                        @PutMapping("/{{{b}}Id}")
                        @ResponseStatus(HttpStatus.NO_CONTENT)
                        {{updateAuth}}public void attach{{A}}{{Name}}(@PathVariable UUID id, @PathVariable UUID {{b}}Id)
                                throws NotFoundException, BusinessRuleException {
                            links.attach(id, {{b}}Id);
                        }

                        /**
                         * Délier un {{B}} d'un {{A}}.
                         *
                         * Sans effet s'ils ne sont pas reliés.
                         *
                         * @param id      identifiant du {{A}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                         * @param {{b}}Id identifiant du {{B}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                         * @return le lien n'existe plus
                         * @throws NotFoundException aucun {{A}} avec cet identifiant
                         */
                        @DeleteMapping("/{{{b}}Id}")
                        @ResponseStatus(HttpStatus.NO_CONTENT)
                        {{updateAuth}}public void detach{{A}}{{Name}}(@PathVariable UUID id, @PathVariable UUID {{b}}Id) throws NotFoundException {
                            links.detach(id, {{b}}Id);
                        }
                    }
                    """, "{{BASE}}.common.controller.Include", "{{BASE}}.common.controller.PageResponse",
                    "{{BASE}}.common.exception.BusinessRuleException", "{{BASE}}.common.exception.NotFoundException",
                    "{{BASE}}.common.model.Page", "{{BASE}}.common.model.PageQuery", "{{BASE}}.{{Apkg}}.port.api.{{A}}{{Name}}ServicePort",
                    "{{BASE}}.{{Bpkg}}.model.{{B}}", "{{BASE}}.{{Bpkg}}.controller.{{B}}Includes", "{{BASE}}.{{Bpkg}}.controller.{{B}}Response",
                    "org.springframework.http.HttpStatus", "org.springframework.web.bind.annotation.DeleteMapping",
                    "org.springframework.web.bind.annotation.GetMapping", "org.springframework.web.bind.annotation.PathVariable",
                    "org.springframework.web.bind.annotation.PutMapping", "org.springframework.web.bind.annotation.RequestMapping",
                    "org.springframework.web.bind.annotation.RequestParam", "org.springframework.web.bind.annotation.ResponseStatus",
                    "org.springframework.web.bind.annotation.RestController", "java.util.UUID");
        }

        String pivotConfiguration() {
            return fill("""
                    package {{BASE}}.{{Apkg}};

                    %s
                    /** Câblage de la relation {{A}}.{{name}} ↔ {{B}} (généré) : le service, et les liens retirés à la suppression. */
                    @Configuration
                    public class {{A}}{{Name}}Configuration {

                        @Bean
                        {{A}}{{Name}}ServicePort {{a}}{{Name}}Service({{A}}{{Name}}PersistencePort links, {{A}}PersistencePort {{as}},
                                                                {{B}}PersistencePort {{bs}}) {
                            return new {{A}}{{Name}}Service(links, {{as}}, {{bs}});
                        }

                        /** Supprimer un {{A}} retire ses liens. */
                        @Bean
                        OnDelete {{a}}{{Name}}On{{A}}Delete({{A}}{{Name}}ServicePort links) {
                            return new OnDelete("{{A}}", links::forget{{A}});
                        }

                        /** Supprimer un {{B}} retire ses liens. */
                        @Bean
                        OnDelete {{a}}{{Name}}On{{B}}Delete({{A}}{{Name}}ServicePort links) {
                            return new OnDelete("{{B}}", links::forget{{B}});
                        }
                    }
                    """, "{{BASE}}.common.model.OnDelete", "{{BASE}}.{{Apkg}}.port.api.{{A}}{{Name}}ServicePort",
                    "{{BASE}}.{{Apkg}}.port.spi.{{A}}{{Name}}PersistencePort", "{{BASE}}.{{Apkg}}.port.spi.{{A}}PersistencePort",
                    "{{BASE}}.{{Bpkg}}.port.spi.{{B}}PersistencePort", "{{BASE}}.{{Apkg}}.service.{{A}}{{Name}}Service",
                    "org.springframework.context.annotation.Bean", "org.springframework.context.annotation.Configuration");
        }

        String pivotTest() {
            return fill("""
                    package {{BASE}}.{{Apkg}};

                    %s
                    import static org.assertj.core.api.Assertions.assertThat;

                    /** Relation {{A}}.{{name}} (belongsToMany {{B}}, générée) : relier, lister, inclure, délier. */
                    class {{A}}{{Name}}RelationTest extends FunctionalTest {

                        @Test
                        void links_are_attached_listed_included_and_detached() throws Exception {
                            String ownerId = {{A}}CrudTest.createOne(this);
                            String targetId = {{B}}CrudTest.createOne(this);
                            String list = {{A}}CrudTest.PATH + "/" + ownerId + "/{{namePath}}";

                            assertThat(send("PUT", list + "/" + targetId, null).status()).isEqualTo(204);
                            assertThat(send("PUT", list + "/" + targetId, null).status()).as("idempotent").isEqualTo(204);
                            Reply lazy = get(list);
                            assertThat(lazy.status()).as(lazy.raw().body()).isEqualTo(200);
                            assertThat(lazy.body().get("totalElements").asLong()).isEqualTo(1);
                            assertThat(lazy.body().at("/items/0/id").asString()).isEqualTo(targetId);
                            Reply eager = get({{A}}CrudTest.PATH + "/" + ownerId + "?include={{name}}");
                            assertThat(eager.body().at("/{{name}}/0/id").asString()).as(eager.raw().body()).isEqualTo(targetId);

                            assertThat(send("PUT", list + "/" + UUID.randomUUID(), null).status()).isEqualTo(422);
                            assertThat(send("PUT", {{A}}CrudTest.PATH + "/" + UUID.randomUUID() + "/{{namePath}}/" + targetId, null).status()).isEqualTo(404);

                            assertThat(send("DELETE", list + "/" + targetId, null).status()).isEqualTo(204);
                            assertThat(get(list).body().get("totalElements").asLong()).isZero();
                        }

                        @Test
                        void deleting_the_{{bSnake}}_removes_its_links() throws Exception {
                            String ownerId = {{A}}CrudTest.createOne(this);
                            String targetId = {{B}}CrudTest.createOne(this);
                            String list = {{A}}CrudTest.PATH + "/" + ownerId + "/{{namePath}}";
                            assertThat(send("PUT", list + "/" + targetId, null).status()).isEqualTo(204);

                            assertThat(send("DELETE", {{B}}CrudTest.PATH + "/" + targetId, null).status()).isEqualTo(204);

                            assertThat(get(list).body().get("totalElements").asLong()).isZero();
                            assertThat(send("DELETE", {{A}}CrudTest.PATH + "/" + ownerId, null).status()).isEqualTo(204);
                        }
                    }
                    """.replace("{{bSnake}}", separated(b.M(), "_")),
                    "{{BASE}}.FunctionalTest", "{{BASE}}.{{Apkg}}.{{A}}CrudTest", "{{BASE}}.{{Bpkg}}.{{B}}CrudTest",
                    "org.junit.jupiter.api.Test", "java.util.UUID");
        }

        // --- hasManyThrough -----------------------------------------------------------------------

        String throughRelation() {
            return fill("""
                    package {{BASE}}.{{Apkg}}.controller;

                    %s
                    /**
                     * Relation hasManyThrough (générée) : les {{Bs}} de chaque {{A}}, par ses {{Cs}} ({{C}}.{{throughFk}}, puis
                     * {{B}}.{{fk}}), {@code ?include={{name}}} : deux requêtes, quelle que soit la taille de la page.
                     */
                    @Component
                    class {{A}}{{Name}}Relation implements Relation<{{A}}> {

                        private final {{C}}ServicePort {{cs}};
                        private final {{B}}ServicePort {{bs}};
                        private final ObjectProvider<{{B}}Includes> {{b}}Includes;

                        {{A}}{{Name}}Relation({{C}}ServicePort {{cs}}, {{B}}ServicePort {{bs}}, ObjectProvider<{{B}}Includes> {{b}}Includes) {
                            this.{{cs}} = {{cs}};
                            this.{{bs}} = {{bs}};
                            this.{{b}}Includes = {{b}}Includes;
                        }

                        @Override
                        public String name() {
                            return "{{name}}";
                        }
                    {{preloaded}}
                        @Override
                        {{readAuth}}public Map<UUID, List<{{B}}Response>> load(List<{{A}}> models, Include nested) {
                            // ponytail: tous les {{Cs}} des {{As}} de la page sont lus ; paginer si un {{A}} en a des milliers.
                            List<{{C}}> through = {{cs}}.listBy{{ThroughFkRel}}(Includes.ids(models, {{A}}::id));
                            Map<UUID, UUID> ownerOf = Includes.perModel(through, {{C}}::id, {{C}}::{{throughFk}});
                            List<{{B}}Response> all = {{b}}Includes.getObject().render({{bs}}.listBy{{FkRel}}(ownerOf.keySet()), nested);
                            Map<UUID, List<{{B}}Response>> byOwner = Includes.groupBy(all, r -> ownerOf.get(r.{{fk}}()));
                            return Includes.perModel(models, {{A}}::id, m -> byOwner.getOrDefault(m.id(), List.of()));
                        }
                    }
                    """, "{{BASE}}.common.controller.Include", "{{BASE}}.common.controller.Includes", "{{BASE}}.common.controller.Relation",
                    "{{BASE}}.{{Apkg}}.model.{{A}}", "{{BASE}}.{{Cpkg}}.model.{{C}}", "{{BASE}}.{{Cpkg}}.port.api.{{C}}ServicePort",
                    "{{BASE}}.{{Bpkg}}.port.api.{{B}}ServicePort", "{{BASE}}.{{Bpkg}}.controller.{{B}}Includes",
                    "{{BASE}}.{{Bpkg}}.controller.{{B}}Response", "org.springframework.beans.factory.ObjectProvider",
                    "org.springframework.stereotype.Component", "java.util.List", "java.util.Map", "java.util.UUID");
        }

        String throughController() {
            return fill(LAZY_HEADER + """
                    /**
                     * Les {{Bs}} d'un {{A}}, par ses {{Cs}}.
                     *
                     * Sous-ressource de la relation {@code {{name}}} : les {{Bs}} des {{Cs}} d'un {{A}}, page par page.
                     */
                    @RestController
                    @RequestMapping("{{Apath}}/{id}/{{namePath}}")
                    public class {{A}}{{Name}}Controller {

                        private final {{A}}ServicePort {{as}};
                        private final {{C}}ServicePort {{cs}};
                        private final {{B}}ServicePort {{bs}};
                        private final {{B}}Includes {{b}}Includes;

                        public {{A}}{{Name}}Controller({{A}}ServicePort {{as}}, {{C}}ServicePort {{cs}}, {{B}}ServicePort {{bs}},
                                                       {{B}}Includes {{b}}Includes) {
                            this.{{as}} = {{as}};
                            this.{{cs}} = {{cs}};
                            this.{{bs}} = {{bs}};
                            this.{{b}}Includes = {{b}}Includes;
                        }

                        /**
                         * Lister les {{Bs}} d'un {{A}}, page par page.
                         *
                         * Ceux de tous ses {{Cs}}, du plus ancien au plus récent.
                         *
                         * @param id      identifiant du {{A}}. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
                         * @param page    numéro de page, à partir de 0. Ex. {@code 0}
                         * @param size    taille de page, de 1 à 100. Ex. {@code 20}
                         * @param include relations des {{Bs}} à inclure, comme pour {@code GET {{Bpath}}/{id}}
                         * @return la page demandée
                         * @throws NotFoundException aucun {{A}} avec cet identifiant
                         */
                        @GetMapping
                        {{lazyAuth}}public PageResponse<{{B}}Response> list{{A}}{{Name}}(@PathVariable UUID id,
                                                                            @RequestParam(defaultValue = "0") int page,
                                                                            @RequestParam(defaultValue = "20") int size,
                                                                            @RequestParam(required = false) String include)
                                throws NotFoundException {
                            {{as}}.get(id);
                            Set<UUID> through = Includes.ids({{cs}}.listBy{{ThroughFkRel}}(List.of(id)), {{C}}::id);
                            Page<{{B}}> result = {{bs}}.listBy{{FkRel}}(through, PageQuery.of(page, size));
                            return PageResponse.of(result, {{b}}Includes.render(result.items(), Include.parse(include)));
                        }
                    }
                    """, lazyImports("{{BASE}}.common.controller.PageResponse", "{{BASE}}.common.controller.Includes",
                    "{{BASE}}.common.model.Page", "{{BASE}}.common.model.PageQuery", "{{BASE}}.{{Bpkg}}.model.{{B}}",
                    "{{BASE}}.{{Cpkg}}.model.{{C}}", "{{BASE}}.{{Cpkg}}.port.api.{{C}}ServicePort", "java.util.List", "java.util.Set",
                    "org.springframework.web.bind.annotation.RequestParam"));
        }

        String throughTest() {
            return fill("""
                    package {{BASE}}.{{Apkg}};

                    %s
                    import static org.assertj.core.api.Assertions.assertThat;

                    /** Relation {{A}}.{{name}} (hasManyThrough {{B}} par {{C}}, générée) : preload et sous-ressource. */
                    class {{A}}{{Name}}RelationTest extends FunctionalTest {

                        @Test
                        void the_{{nameSnake}}_are_loaded_through_the_{{cs}}() throws Exception {
                            String ownerId = {{A}}CrudTest.createOne(this);
                            String throughId = {{C}}CrudTest.createOne(this, "{{throughFk}}", ownerId);
                            String targetId = {{B}}CrudTest.createOne(this, "{{fk}}", throughId);

                            Reply lazy = get({{A}}CrudTest.PATH + "/" + ownerId + "/{{namePath}}");
                            assertThat(lazy.status()).as(lazy.raw().body()).isEqualTo(200);
                            assertThat(lazy.body().at("/items/0/id").asString()).isEqualTo(targetId);
                            Reply eager = get({{A}}CrudTest.PATH + "/" + ownerId + "?include={{name}}");
                            assertThat(eager.body().at("/{{name}}/0/id").asString()).as(eager.raw().body()).isEqualTo(targetId);
                            assertThat(get({{A}}CrudTest.PATH + "/" + UUID.randomUUID() + "/{{namePath}}").status()).isEqualTo(404);
                        }
                    }
                    """, "{{BASE}}.FunctionalTest", "{{BASE}}.{{Apkg}}.{{A}}CrudTest", "{{BASE}}.{{Bpkg}}.{{B}}CrudTest",
                    "{{BASE}}.{{Cpkg}}.{{C}}CrudTest", "org.junit.jupiter.api.Test", "java.util.UUID");
        }
    }

    /** Ajoute la relation à la réponse de A, entre repères : champ, valeur, doc, imports. */
    static void addToResponse(Path response, String name, String type, String doc, List<String> imports) throws IOException {
        String text = Files.readString(response);
        String fieldsAnchor = "        // hexa:anchor relation-fields\n";
        String valuesAnchor = "                // hexa:anchor relation-values\n";
        if (!text.contains(fieldsAnchor) || !text.contains(valuesAnchor)) {
            fail(response + " : repères « hexa:anchor relation-fields / relation-values » introuvables.");
        }
        text = text.replace(fieldsAnchor, "        // hexa:begin relation-" + name + "\n        , @JsonInclude(JsonInclude.Include.NON_NULL) "
                + type + " " + name + "\n        // hexa:end relation-" + name + "\n" + fieldsAnchor);
        text = text.replace(valuesAnchor, "                // hexa:begin relation-" + name + "\n                , (" + type
                + ") relations.apply(\"" + name + "\")\n                // hexa:end relation-" + name + "\n" + valuesAnchor);
        Matcher docEnd = Pattern.compile("(?m)^ \\*/\\R(?=public record)").matcher(text);
        if (docEnd.find()) text = text.substring(0, docEnd.start()) + " * @param " + name + " " + doc + "\n" + text.substring(docEnd.start());
        for (String i : concat(imports, "com.fasterxml.jackson.annotation.JsonInclude")) {
            String line = "import " + i + ";\n";
            if (text.contains(line)) continue;
            int at = text.indexOf("\n\n", text.indexOf("package ")) + 2;
            text = text.substring(0, at) + line + text.substring(at);
        }
        Files.writeString(response, sortImports(text));
    }

    static List<String> concat(List<String> list, String more) {
        List<String> all = new ArrayList<>(list);
        all.add(more);
        return all;
    }

    /** Trie le bloc d'imports (non statiques) d'un fichier. */
    static String sortImports(String text) {
        Matcher block = Pattern.compile("(?m)(^import (?!static)[^;]+;\\R)+").matcher(text);
        if (!block.find()) return text;
        String sorted = new TreeSet<>(List.of(block.group().split("\\R"))).stream().filter(l -> !l.isBlank())
                .collect(Collectors.joining("\n", "", "\n"));
        return text.substring(0, block.start()) + sorted + text.substring(block.end());
    }

    /** Réécrit la liste des relations dans la doc du paramètre {@code include} du contrôleur de A. */
    static void updateIncludeDoc(Path root, String base, ModelInfo a, String name, boolean add) throws IOException {
        Path controller = src(root, base, a.pkg(), "application", "main", "controller/" + a.M() + "Controller");
        String text = Files.readString(controller);
        Matcher current = Pattern.compile("Disponibles : ([^.]*)\\.").matcher(text);
        if (!current.find()) return;   // doc modifiée à la main : on n'y touche pas
        List<String> names = new ArrayList<>(current.group(1).equals("aucune") ? List.of() : List.of(current.group(1).split(", ")));
        if (add) names.add(name);
        else names.remove(name);
        String updated = Pattern.compile("(?m)^(\\s*\\* @param include\\s+).*$").matcher(text)
                .replaceAll(m -> Matcher.quoteReplacement(m.group(1) + includeDoc(names)));
        Files.writeString(controller, updated);
    }

    /** {@code relation:remove A nom} : les fichiers de la relation, ses champs dans la réponse, sa table de liaison. */
    static void removeRelation(Path root, String base, String A, String name, boolean yes) throws IOException {
        ModelInfo a = info(root, base, A);
        Path response = src(root, base, a.pkg(), "application", "main", "controller/" + A + "Response");
        String text = Files.readString(response);
        if (!text.contains("// hexa:begin relation-" + name + "\n")) {
            if (text.contains("relations.apply(\"" + name + "\")")) {
                fail("« " + name + " » vient d'un champ de " + A + " (belongsTo) : elle part avec le champ (voir docs/GENERATEUR.md).");
            }
            fail(A + " n'a pas de relation « " + name + " » générée par relation:add.");
        }
        String prefix = A + capitalize(name);
        Pattern own = Pattern.compile(prefix + "(Relation|Controller|Configuration|RelationTest|ServicePort|Service|ServiceTest"
                + "|PersistencePort|Entity|SpringDataRepository|JpaAdapter)\\.java");
        List<Path> files = new ArrayList<>();
        for (String module : List.of("domain", "application", "infrastructure", "launcher")) {
            for (String scope : List.of("main", "test")) {
                Path dir = root.resolve(module).resolve("src").resolve(scope).resolve("java").resolve(base.replace('.', '/')).resolve(a.pkg());
                if (!Files.isDirectory(dir)) continue;
                try (Stream<Path> walk = Files.walk(dir)) {
                    walk.filter(p -> own.matcher(p.getFileName().toString()).matches()).forEach(files::add);
                }
            }
        }
        Path migrations = root.resolve("launcher/src/main/resources/db/migration");
        String pivot = separated(A, "_") + "_" + separated(name, "_");
        if (Files.isDirectory(migrations)) {
            try (Stream<Path> list = Files.list(migrations)) {
                list.filter(p -> p.getFileName().toString().endsWith("__create_" + pivot + ".sql")).forEach(files::add);
            }
        }

        // Du code ajouté à la main qui importe ces classes ne compilerait plus : on refuse.
        List<String> classes = files.stream().map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".java"))
                .map(n -> n.substring(0, n.length() - 5)).toList();
        List<String> users = new ArrayList<>();
        for (String module : List.of("domain", "application", "infrastructure", "launcher")) {
            Path src = root.resolve(module).resolve("src");
            if (!Files.isDirectory(src)) continue;
            try (Stream<Path> walk = Files.walk(src)) {
                for (Path f : walk.filter(p -> p.toString().endsWith(".java") && !files.contains(p)).toList()) {
                    // Les blocs posés par la relation elle-même (test désactivé) partent avec elle.
                    String code = Files.readString(f).replaceAll("(?s)// hexa:begin relation-" + Pattern.quote(A + "." + name)
                            + "\\R.*?// hexa:end relation-" + Pattern.quote(A + "." + name), "");
                    if (classes.stream().anyMatch(c -> Pattern.compile("\\b" + c + "\\b").matcher(code).find())) {
                        users.add(root.relativize(f).toString());
                    }
                }
            }
        }
        if (!users.isEmpty()) fail("Impossible : ces fichiers utilisent encore la relation :\n  " + String.join("\n  ", users));

        System.out.println("Seront supprimés :");
        files.forEach(f -> System.out.println("  - " + root.relativize(f)));
        System.out.println("  ~ " + root.relativize(response) + "  (champ " + name + ")");
        if (files.stream().anyMatch(f -> f.toString().endsWith(".sql"))) {
            System.out.println("\n⚠️  Si cette migration a déjà été appliquée sur une base partagée (recette, prod), ne la supprimez pas :"
                    + "\n    ajoutez plutôt une migration « DROP TABLE ». Supprimer est sans risque en dev (H2 en mémoire).");
        }
        if (!yes) {
            if (System.console() == null) fail("\nAjoutez --yes pour confirmer (aucune console interactive).");
            String answer = System.console().readLine("\nConfirmer ? [o/N] ");
            if (answer == null || !answer.trim().toLowerCase().startsWith("o")) fail("Annulé, rien n'a été supprimé.");
        }

        for (Path f : files) Files.delete(f);
        // Tests désactivés par la règle --on-delete de la relation : rétablis.
        try (Stream<Path> tests = Files.walk(root.resolve("launcher/src/test/java"))) {
            String marker = "relation-" + A + "." + name;
            for (Path t : tests.filter(p -> p.toString().endsWith(".java")).toList()) {
                String code = Files.readString(t);
                if (!code.contains("// hexa:begin " + marker + "\n")) continue;
                Files.writeString(t, code.replaceAll("(?m)^[ \\t]*// hexa:begin " + Pattern.quote(marker) + "\\R(?s:.*?)^[ \\t]*// hexa:end "
                        + Pattern.quote(marker) + "\\R", ""));
            }
        }
        text = text.replaceAll("(?m)^[ \\t]*// hexa:begin relation-" + name + "\\R(?s:.*?)^[ \\t]*// hexa:end relation-" + name + "\\R", "");
        text = text.replaceAll("(?m)^ \\* @param " + name + " .*\\R", "");
        // Imports devenus inutiles (réponse de B, List).
        Matcher imports = Pattern.compile("(?m)^import ([\\w.]+)\\.(\\w+);\\R").matcher(text);
        StringBuilder kept = new StringBuilder();
        while (imports.find()) {
            String simple = imports.group(2);
            String rest = text.substring(0, imports.start()) + text.substring(imports.end());
            boolean used = Pattern.compile("\\b" + simple + "\\b").matcher(rest.replaceAll("(?m)^import .*$", "")).find();
            imports.appendReplacement(kept, used ? Matcher.quoteReplacement(imports.group()) : "");
        }
        imports.appendTail(kept);
        Files.writeString(response, kept.toString());
        updateIncludeDoc(root, base, a, name, false);
        System.out.println("Relation " + A + "." + name + " retirée. Ensuite : ./hexa test");
    }

    static void fail(String message) {
        System.err.println(message);
        System.exit(1);
    }
}
