import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.MalformedInputException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Point d'entrée unique des commandes du projet : {@code ./hexa <commande>} (Windows : {@code hexa <commande>}).
 * Sans argument : la liste des commandes. Les commandes délèguent aux scripts voisins (GenerateModule, SetRepository)
 * et à Maven ; seul {@code init} (l'assistant de création de projet) vit ici.
 */
public class Hexa {

    static final Path ROOT = Path.of("").toAbsolutePath();
    static final boolean WINDOWS = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
    static final BufferedReader IN = new BufferedReader(new InputStreamReader(System.in));

    static final String HELP = """
            Usage : ./hexa <commande> [arguments]

              init                                  Assistant : transforme ce template en votre projet (questions pas à pas)
              module:create <Modèle> <champ:Type>…  Génère un module CRUD complet   ex. module:create User email:String age:Integer
                                                    Référence (belongsTo) : author:User, facultative : parent:Category:optional
              module:remove <Modèle> [--yes]        Retire un module (refusé s'il est encore référencé)
              relation:add <A> <type> <B> [options]  Relation entre modules : hasMany hasOne belongsToMany hasManyThrough
                                                    ex. relation:add User hasMany Post --on-delete=cascade
              relation:remove <A> <nom> [--yes]     Retire une relation ajoutée par relation:add
              feature:list                          Les outils disponibles (cache, verrous, messages, stockage) et ceux installés
              feature:add <outil>…                  Ajoute un outil : code, dépendances, configuration   ex. feature:add cache storage
              feature:remove <outil>… [--yes]       Retire un outil (refusé si votre code s'en sert encore)
              db:use <base>                         Choisit la base de données, à tout moment   ex. db:use postgres
                                                    %s
              migration:create <description>        Crée une migration SQL vide    ex. migration:create add_phone_to_users
              index:add <Modèle> <champ>…           Indexe un ou des champs filtrés/triés souvent   ex. index:add Post status createdAt
              search:index <Modèle>                 Recherche ?q= par index plein texte (PostgreSQL, MySQL, MariaDB)   ex. search:index Post
              repo:set <URL git>                    Change l'URL du dépôt partout  ex. repo:set git@github.com:acme/orders-api.git
              ci:use <github | gitlab | none>       Choisit la CI (tests, puis image Docker publiée)   ex. ci:use gitlab
              dev                                   Lance l'API (http://localhost:8080, doc : /docs)
              test                                  ./mvnw verify (tests + règles d'architecture)
              generator:verify                      Vérifie le générateur de bout en bout (après l'avoir modifié)
              features:verify [base…]               Vérifie tous les outils et toutes les bases (après en avoir modifié un)
            """;

    public static void main(String[] args) throws Exception {
        if (!Files.exists(ROOT.resolve("domain/pom.xml")) || !Files.isDirectory(ROOT.resolve("launcher"))) {
            fail("À lancer depuis la racine du projet.");
        }
        if (args.length == 0 || Set.of("help", "-h", "--help").contains(args[0])) {
            System.out.print(HELP.formatted(String.join(" | ", DATABASES)));
            return;
        }
        List<String> rest = Arrays.asList(args).subList(1, args.length);
        int code = switch (args[0]) {
            case "init" -> init();
            case "module:create" -> script("GenerateModule.java", rest);
            case "module:remove" -> script("GenerateModule.java", concat(List.of("--remove"), rest));
            case "relation:add" -> script("GenerateModule.java", concat(List.of("--relation", "add"), rest));
            case "relation:remove" -> script("GenerateModule.java", concat(List.of("--relation", "remove"), rest));
            case "feature:list" -> listFeatures();
            case "feature:add" -> addFeatures(rest);
            case "feature:remove" -> removeFeatures(rest);
            case "db:use" -> useDatabase(rest);
            case "migration:create" -> createMigration(rest);
            case "index:add" -> addIndex(rest);
            case "search:index" -> searchIndex(rest);
            case "repo:set" -> script("SetRepository.java", rest);
            case "ci:use" -> useCi(rest);
            case "dev" -> run(concat(mvnw(), List.of("-q", "-pl", "launcher", "-am", "spring-boot:run")));
            case "test" -> run(concat(mvnw(), List.of("verify")));
            case "generator:verify" -> run(List.of("bash", "scripts/verify-generator.sh"));
            case "features:verify" -> run(concat(List.of("bash", "scripts/verify-features.sh"), rest));
            default -> {
                System.err.println("Commande inconnue « " + args[0] + " ».\n");
                System.err.print(HELP.formatted(String.join(" | ", DATABASES)));
                yield 1;
            }
        };
        System.exit(code);
    }

    // ---------------------------------------------------------------------------------------------- init

    static int init() throws Exception {
        String rootPom = Files.readString(ROOT.resolve("pom.xml"));
        // Le groupId/artifactId du projet sont les premiers après le bloc <parent> (celui de Spring Boot).
        String afterParent = rootPom.substring(rootPom.indexOf("</parent>"));
        String oldGroup = tag(afterParent, "groupId");
        String oldArtifact = tag(afterParent, "artifactId");
        String oldPackage = basePackage();

        System.out.println("""

                  Hexa — création d'un projet à partir du template
                  Entrée = valeur proposée entre [crochets]. Rien n'est modifié avant la confirmation finale.
                """);

        String folder = ROOT.getFileName().toString().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        String name = ask("Nom du projet (artifactId)", folder.isEmpty() ? oldArtifact : folder, "[a-z][a-z0-9-]*",
                "minuscules, chiffres et tirets, ex. orders-api");
        String group = ask("groupId Maven", "com.example", "[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)*", "ex. com.acme");
        String pkg = ask("Package Java racine", group + "." + name.replace("-", ""), "[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)*",
                "ex. com.acme.orders");
        String title = ask("Titre de l'API (page /docs)", capitalize(name.replace('-', ' ')), "[^\"#]+", "sans \" ni #");
        String repo = ask("URL du dépôt git (vide = plus tard, ./hexa repo:set)", "", "|git@.+|https://.+",
                "git@hôte:groupe/projet.git ou https://hôte/groupe/projet");
        String hosted = ciOf(repo);
        String ci = hosted == null ? choose("CI (tests, puis image Docker)", "github", "gitlab", "none")
                : hosted.equals("github") ? choose("CI (tests, puis image Docker)", "github", "gitlab", "none")
                : choose("CI (tests, puis image Docker)", "gitlab", "github", "none");
        String database = choose("Base de données", DATABASES.toArray(String[]::new));
        String tools = ask("Outils à ajouter, séparés par des espaces (" + String.join(" ", TOOLS.keySet()) + ")", "",
                "|(" + String.join("|", TOOLS.keySet()) + ")( (" + String.join("|", TOOLS.keySet()) + "))*",
                "parmi " + String.join(", ", TOOLS.keySet()) + " ; vide = aucun (ajout possible plus tard : ./hexa feature:add)");
        Map<String, String> drivers = new LinkedHashMap<>();
        for (String tool : tools.isEmpty() ? List.<String>of() : List.of(tools.split(" "))) {
            drivers.put(tool, choose("Driver " + tool, TOOLS.get(tool)));
        }
        String auth = choose("Authentification (local : comptes et mots de passe chez nous ; keycloak : connexion chez Keycloak)",
                "aucune", "local", "keycloak");
        String token = auth.equals("local") ? choose("Jeton d'accès (jwt : signé ; opaque : aléatoire, révocation immédiate)", "jwt", "opaque") : "";
        String module = ask("Premier module à générer (vide = aucun)", "", "|[A-Z][A-Za-z0-9]*( \\S+)*",
                "ex. Product name:String price:BigDecimal");
        boolean resetGit = Files.isDirectory(ROOT.resolve(".git"))
                && yes("Repartir d'un historique git vierge (supprime celui du template)", true);

        System.out.printf("""

                  Récapitulatif
                    projet    %s  (groupId %s)
                    package   %s
                    titre     %s
                    dépôt     %s
                    ci        %s
                    base      %s
                    outils    %s
                    auth      %s
                    module    %s
                    git       %s
                %n""", name, group, pkg, title, repo.isEmpty() ? "(plus tard)" : repo, ci, database,
                drivers.isEmpty() ? "(aucun)" : drivers.entrySet().stream().map(d -> d.getKey() + "=" + d.getValue()).collect(Collectors.joining("  ")),
                auth + (token.isEmpty() ? "" : " (" + token + ")"),
                module.isEmpty() ? "(aucun)" : module, resetGit ? "nouvel historique" : "inchangé");
        if (!yes("Appliquer", true)) {
            System.out.println("Abandon : rien n'a été modifié.");
            return 0;
        }

        // 1. Package : déplacer les sources, puis remplacer le nom partout (code, docs, scripts).
        if (!pkg.equals(oldPackage)) {
            movePackage(oldPackage, pkg);
            replaceEverywhere(Map.of(oldPackage, pkg, oldPackage.replace('.', '/'), pkg.replace('.', '/')));
        }

        // 2. Maven : groupId et artifactId du projet (et des références <parent> des modules).
        for (String module4 : List.of("", "domain/", "application/", "infrastructure/", "launcher/")) {
            Path pom = ROOT.resolve(module4 + "pom.xml");
            String s = Files.readString(pom)
                    .replace("<groupId>" + oldGroup + "</groupId>", "<groupId>" + group + "</groupId>")
                    .replace("<artifactId>" + oldArtifact + "</artifactId>", "<artifactId>" + name + "</artifactId>")
                    .replace("<name>" + oldArtifact + "</name>", "<name>" + name + "</name>");
            Files.writeString(pom, s);
        }

        // 3. Configuration : nom de l'application, titre de la doc.
        Path yaml = ROOT.resolve(CONFIG);
        String config = Files.readString(yaml);
        config = once(config, "(?m)^(  application:\\n    name: )\\S+", name);
        config = once(config, "(?m)^(    title: ).*?(\\s+#.*)?$", "\"" + title + "\"");
        config = once(config, "(?m)^(  page-title: ).*$", "\"" + title + " — documentation\"");
        Files.writeString(yaml, config);

        // 4. Base de données (toujours réinstallée : ses noms suivent le nouvel artifactId) et outils, avec leur driver.
        Pack currentDb = installedDatabase();
        if (currentDb != null) uninstall(currentDb);
        install(pack("db-" + database));
        for (Map.Entry<String, String> d : drivers.entrySet()) {
            if (addFeatures(List.of(d.getKey())) != 0) return 1;
            String c = Files.readString(yaml);
            Files.writeString(yaml, once(c, "(?m)^(  " + TOOLS_CONFIG.get(d.getKey()) + ":\\n    driver: )\\w+", d.getValue()));
        }

        if (!auth.equals("aucune")) {
            if (addFeatures(List.of("auth-" + auth)) != 0) return 1;
            if (token.equals("opaque")) {
                String c = Files.readString(yaml);
                Files.writeString(yaml, once(c, "(?m)^(    token: )\\w+", "opaque"));
            }
        }

        // 5. Dépôt git et CI.
        if (!repo.isEmpty() && script("SetRepository.java", List.of(repo)) != 0) return 1;
        useCi(List.of(ci));
        if (resetGit) {
            deleteTree(ROOT.resolve(".git"));
            run(List.of("git", "init", "-q", "-b", "main"));
            if (!repo.isEmpty()) run(List.of("git", "remote", "add", "origin", repo));
        }

        // 6. create.sh ne sert qu'à créer un projet depuis le template : inutile dans le projet créé. Le guide des
        //    agents IA est le seul dossier agent/ : pas de fichiers propres à un outil (CLAUDE.md, .claude/…).
        Files.deleteIfExists(ROOT.resolve("create.sh"));
        for (String file : List.of("CLAUDE.md", "CONTEXT.md", "AGENTS.md")) Files.deleteIfExists(ROOT.resolve(file));
        if (Files.isDirectory(ROOT.resolve(".claude"))) deleteTree(ROOT.resolve(".claude"));

        // 7. Premier module.
        if (!module.isEmpty() && script("GenerateModule.java", List.of(module.split("\\s+"))) != 0) return 1;

        System.out.printf("""

                  ✓ Projet « %s » prêt.

                    ./hexa dev        lancer l'API  → http://localhost:8080/docs
                    ./hexa test       tout vérifier
                    ./hexa            toutes les commandes
                %s%n""", name, needsServices(database, drivers.values()) || auth.equals("keycloak")
                ? "\n    Services choisis : les démarrer en local avec  docker compose -f compose.dev.yaml up -d\n"
                : "");
        return 0;
    }

    static boolean needsServices(String database, java.util.Collection<String> drivers) {
        return !Set.of("h2", "sqlite").contains(database) || !Set.of("local", "memory").containsAll(drivers);
    }

    /** Déplace le package dans chaque dossier de sources Java : les 4 modules, et les outils de features/. */
    static void movePackage(String from, String to) throws IOException {
        List<Path> sourceRoots;
        try (Stream<Path> walk = Files.walk(ROOT)) {
            sourceRoots = walk.filter(Files::isDirectory)
                    .filter(d -> d.endsWith(Path.of("src", "main", "java")) || d.endsWith(Path.of("src", "test", "java")))
                    .filter(d -> { for (Path part : ROOT.relativize(d)) if (SKIPPED_DIRS.contains(part.toString())) return false; return true; })
                    .toList();
        }
        for (Path java : sourceRoots) {
            Path source = java.resolve(from.replace('.', '/'));
            if (!Files.isDirectory(source)) continue;
            // Par un dossier temporaire : la cible peut être à l'intérieur de la source (a.b → a.b.c).
            Path tmp = java.resolve(".hexa-move");
            Files.move(source, tmp);
            deleteEmptyParents(source.getParent(), java);
            Path target = java.resolve(to.replace('.', '/'));
            Files.createDirectories(target.getParent());
            Files.move(tmp, target);
        }
    }

    static void deleteEmptyParents(Path dir, Path stop) throws IOException {
        while (!dir.equals(stop)) {
            try (Stream<Path> children = Files.list(dir)) {
                if (children.findAny().isPresent()) return;
            }
            Files.delete(dir);
            dir = dir.getParent();
        }
    }

    static final Set<String> SKIPPED_DIRS = Set.of(".git", "target", "node_modules", ".idea", ".mvn");
    static final Set<String> TEXT = Set.of("md", "xml", "yaml", "yml", "java", "sh", "properties", "txt", "json", "sql", "cmd");

    static void replaceEverywhere(Map<String, String> replacements) throws IOException {
        try (Stream<Path> files = Files.walk(ROOT)) {
            for (Path file : files.filter(Files::isRegularFile).filter(Hexa::isText).toList()) {
                String content;
                try {
                    content = Files.readString(file);
                } catch (MalformedInputException binary) {
                    continue;
                }
                String updated = content;
                for (Map.Entry<String, String> r : replacements.entrySet()) updated = updated.replace(r.getKey(), r.getValue());
                if (!updated.equals(content)) Files.writeString(file, updated);
            }
        }
    }

    static boolean isText(Path file) {
        Path relative = ROOT.relativize(file);
        if (relative.getName(0).toString().equals("storage")) return false;   // fichiers uploadés (driver local), pas le package adapter/storage
        for (Path part : relative) if (SKIPPED_DIRS.contains(part.toString())) return false;
        if (file.getParent().endsWith(Path.of("META-INF", "services"))) return true;   // fournisseurs Java : noms de classes
        String n = file.getFileName().toString();
        int dot = n.lastIndexOf('.');
        return dot > 0 && TEXT.contains(n.substring(dot + 1));
    }

    /** Horodatage yyyyMMddHHmmss strictement supérieur à toute migration existante (deux créations dans la même seconde). */
    static long nextMigrationVersion(Path dir) throws IOException {
        long version = Long.parseLong(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")));
        // Une seule suite de versions pour db/migration et db/vendor/<base> (lus ensemble par Flyway).
        Path db = dir.getParent() != null && dir.getParent().getFileName() != null && dir.getParent().getFileName().toString().equals("vendor")
                ? dir.getParent().getParent() : dir.getParent();
        if (db == null || !Files.isDirectory(db)) return version;
        try (Stream<Path> files = Files.walk(db)) {
            for (Path f : files.toList()) {
                Matcher m = Pattern.compile("V(\\d{14})__.*\\.sql").matcher(f.getFileName().toString());
                if (m.matches()) version = Math.max(version, Long.parseLong(m.group(1)) + 1);
            }
        }
        return version;
    }

    // ---------------------------------------------------------------------------------------------- outils (features/)
    //
    // Un outil = un dossier features/<nom>/ : ses fichiers, rangés comme dans le projet, et un manifeste feature.txt :
    //   description: …        requires: redis        hidden: true (outil interne, ajouté par dépendance)
    //   @@ <fichier> <ancre>   puis le bloc à insérer dans <fichier>, avant la ligne « hexa:anchor <ancre> ».
    // Un bloc inséré est entouré de « hexa:begin <outil> » / « hexa:end <outil> » : c'est ce qui permet de le retirer,
    // et de savoir si l'outil est installé. {{artifact}} et {{database}} y sont remplacés par le nom du projet.

    static final String CONFIG = "launcher/src/main/resources/application.yaml";
    static final List<String> DATABASES = List.of("h2", "postgres", "mysql", "mariadb", "sqlite", "oracle", "sqlserver");
    /** Outil → ses drivers (le premier est celui par défaut). */
    static final Map<String, String[]> TOOLS = new LinkedHashMap<>();
    static final Map<String, String> TOOLS_CONFIG = Map.of("cache", "cache", "lock", "lock", "mail", "mail", "messaging", "messaging", "storage", "storage");
    static {
        TOOLS.put("cache", new String[]{"memory", "redis"});
        TOOLS.put("lock", new String[]{"memory", "redis"});
        TOOLS.put("mail", new String[]{"memory", "smtp"});
        TOOLS.put("messaging", new String[]{"memory", "rabbitmq"});
        TOOLS.put("storage", new String[]{"local", "s3"});
    }

    record Fragment(String file, String anchor, String content) {}

    record Pack(String name, Path dir, Map<String, String> header, List<Fragment> fragments) {
        String description() { return header.getOrDefault("description", ""); }
        List<String> requires() { String r = header.getOrDefault("requires", "").trim(); return r.isEmpty() ? List.of() : List.of(r.split("\\s+")); }
        boolean hidden() { return header.getOrDefault("hidden", "false").equals("true"); }
        List<String> conflicts() { String c = header.getOrDefault("conflicts", "").trim(); return c.isEmpty() ? List.of() : List.of(c.split("\\s+")); }

        /** Les fichiers de l'outil, en chemins relatifs au projet. */
        List<Path> files() throws IOException {
            try (Stream<Path> walk = Files.walk(dir)) {
                return walk.filter(Files::isRegularFile).map(dir::relativize)
                        .filter(p -> !p.toString().equals("feature.txt")).sorted().toList();
            }
        }
    }

    static Path featuresDir() {
        return ROOT.resolve("features");
    }

    static Pack pack(String name) throws IOException {
        Path dir = featuresDir().resolve(name);
        if (!name.matches("[a-z0-9-]+") || !Files.isRegularFile(dir.resolve("feature.txt"))) {
            fail("Outil inconnu « " + name + " ». Voir : ./hexa feature:list");
        }
        Map<String, String> header = new LinkedHashMap<>();
        List<Fragment> fragments = new ArrayList<>();
        String file = null, anchor = null;
        StringBuilder content = new StringBuilder();
        for (String line : Files.readAllLines(dir.resolve("feature.txt"))) {
            if (line.startsWith("@@ ")) {
                if (file != null) fragments.add(new Fragment(file, anchor, content.toString().stripTrailing() + "\n"));
                String[] parts = line.substring(3).trim().split("\\s+");
                file = parts[0];
                anchor = parts[1];
                content.setLength(0);
            } else if (file != null) {
                content.append(line).append('\n');
            } else if (line.contains(":") && !line.startsWith("#")) {
                header.put(line.substring(0, line.indexOf(':')).trim(), line.substring(line.indexOf(':') + 1).trim());
            }
        }
        if (file != null) fragments.add(new Fragment(file, anchor, content.toString().stripTrailing() + "\n"));
        return new Pack(name, dir, header, fragments);
    }

    static List<Pack> allPacks() throws IOException {
        if (!Files.isDirectory(featuresDir())) return List.of();
        List<Pack> packs = new ArrayList<>();
        try (Stream<Path> dirs = Files.list(featuresDir())) {
            for (Path d : dirs.filter(Files::isDirectory).sorted().toList()) packs.add(pack(d.getFileName().toString()));
        }
        return packs;
    }

    static boolean installed(Pack pack) throws IOException {
        Fragment first = pack.fragments().get(0);
        return Files.readString(ROOT.resolve(first.file())).contains("hexa:begin " + pack.name());
    }

    static Pack installedDatabase() throws IOException {
        for (Pack p : allPacks()) if (p.name().startsWith("db-") && installed(p)) return p;
        return null;
    }

    static int listFeatures() throws IOException {
        System.out.println("\n  Outils (./hexa feature:add <outil>) :\n");
        for (Pack p : allPacks()) {
            if (p.hidden() || p.name().startsWith("db-")) continue;
            System.out.printf("    %s %-10s %s%n", installed(p) ? "✓" : " ", p.name(), p.description());
        }
        Pack db = installedDatabase();
        System.out.println("\n  Base de données : " + (db == null ? "aucune" : db.name().substring(3))
                + "   (changer : ./hexa db:use " + String.join(" | ", DATABASES) + ")\n");
        return 0;
    }

    static int addFeatures(List<String> names) throws IOException {
        if (names.isEmpty()) fail("Usage : ./hexa feature:add <outil>…   Voir : ./hexa feature:list");
        for (String name : names) {
            if (name.startsWith("db-")) fail("Une base de données se choisit avec ./hexa db:use " + name.substring(3));
            Pack pack = pack(name);
            if (installed(pack)) {
                System.out.println("  « " + name + " » est déjà installé.");
                continue;
            }
            checkClassNames(pack);
            // Deux outils qui s'excluent (auth-local / auth-keycloak) : l'un remplace l'autre, le socle commun reste.
            for (Pack replaced : allPacks()) {
                String other = replaced.name();
                if (!pack.conflicts().contains(other) || !installed(replaced)) continue;
                List<String> users = usagesOutside(replaced, pack);
                if (!users.isEmpty()) {
                    fail("« " + name + " » remplace « " + other + " », mais votre code l'utilise encore — rien n'a été modifié :\n  "
                            + String.join("\n  ", users));
                }
                System.out.println("\n  « " + name + " » remplace « " + other + " ».");
                uninstall(replaced);
            }
            installWithRequirements(pack);
            if (pack.header().containsKey("next")) System.out.println("\n  " + pack.header().get("next"));
        }
        System.out.println("\n  Ensuite : ./hexa test");
        return 0;
    }

    /**
     * Noms de classes uniques dans tout le code (beans Spring, ADR-0003) : un module « Profile » généré avant l'outil auth
     * empêcherait l'API de démarrer. Vérifié avant toute modification, pour l'outil et ce dont il a besoin.
     */
    static void checkClassNames(Pack pack) throws IOException {
        Set<String> packFiles = new HashSet<>();
        for (Pack p : allPacks()) for (Path f : p.files()) packFiles.add(f.toString());
        Map<String, String> incoming = new LinkedHashMap<>();
        List<Pack> todo = new ArrayList<>(List.of(pack));
        for (int i = 0; i < todo.size(); i++) {
            Pack p = todo.get(i);
            if (installed(p)) continue;
            for (String r : p.requires()) todo.add(pack(r));
            for (Path f : p.files()) {
                String name = f.getFileName().toString();
                if (f.toString().replace('\\', '/').contains("/src/main/java/") && !name.equals("package-info.java")) incoming.put(name, p.name());
            }
        }
        List<String> taken = new ArrayList<>();
        for (String module : List.of("domain", "application", "infrastructure", "launcher")) {
            Path src = ROOT.resolve(module).resolve("src/main/java");
            if (!Files.isDirectory(src)) continue;
            try (Stream<Path> files = Files.walk(src)) {
                for (Path f : files.filter(Files::isRegularFile).toList()) {
                    String rel = ROOT.relativize(f).toString();
                    if (incoming.containsKey(f.getFileName().toString()) && !packFiles.contains(rel)) {
                        taken.add(rel + "  (même nom qu'une classe de « " + incoming.get(f.getFileName().toString()) + " »)");
                    }
                }
            }
        }
        if (!taken.isEmpty()) {
            fail("« " + pack.name() + " » ne peut pas être ajouté : ces classes portent le nom d'une des siennes (beans Spring en double)"
                    + " — renommer ou retirer le module d'abord ; rien n'a été modifié :\n  " + String.join("\n  ", taken));
        }
    }

    /** Ce dont l'outil a besoin d'abord (récursivement : auth → cache → redis), puis l'outil. */
    static void installWithRequirements(Pack pack) throws IOException {
        for (String required : pack.requires()) {
            Pack r = pack(required);
            if (!installed(r)) installWithRequirements(r);
        }
        install(pack);
    }

    static void install(Pack pack) throws IOException {
        System.out.println("\n  + " + pack.name() + " — " + pack.description());
        for (Path file : pack.files()) {
            Path target = ROOT.resolve(timestamped(file));
            if (Files.exists(target)) {
                System.out.println("    = " + ROOT.relativize(target) + "  (déjà présent, gardé)");
                continue;
            }
            Files.createDirectories(target.getParent());
            Files.copy(pack.dir().resolve(file), target);
            System.out.println("    + " + ROOT.relativize(target));
        }
        for (Fragment f : pack.fragments()) {
            Path target = ROOT.resolve(f.file());
            String text = Files.readString(target);
            Matcher anchor = Pattern.compile("(?m)^([ \\t]*).*hexa:anchor " + Pattern.quote(f.anchor()) + "\\b.*$").matcher(text);
            if (!anchor.find()) fail(f.file() + " : repère « hexa:anchor " + f.anchor() + " » introuvable (outil " + pack.name() + ").");
            String indent = anchor.group(1);
            String[] marks = markers(f.file(), pack.name());
            String block = indent + marks[0] + "\n" + substitute(f.content()) + indent + marks[1] + "\n";
            Files.writeString(target, text.substring(0, anchor.start()) + block + text.substring(anchor.start()));
            System.out.println("    ~ " + f.file());
        }
        // Modules générés avant l'outil auth : verrouillés par rôle, comme s'ils avaient été générés avec.
        if (pack.name().equals("auth")) {
            try {
                if (script("GenerateModule.java", List.of("--protect")) != 0) fail("Verrouillage par rôle des modules : échec (voir ci-dessus).");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            }
        }
    }

    static int removeFeatures(List<String> args) throws IOException {
        boolean yes = args.contains("--yes");
        List<String> names = args.stream().filter(a -> !a.equals("--yes")).toList();
        if (names.isEmpty()) fail("Usage : ./hexa feature:remove <outil>… [--yes]");
        for (String name : names) {
            Pack pack = pack(name);
            if (!installed(pack)) {
                System.out.println("  « " + name + " » n'est pas installé.");
                continue;
            }
            for (Pack other : allPacks()) {
                if (other.requires().contains(name) && installed(other) && !names.contains(other.name())) {
                    fail("« " + other.name() + " » utilise « " + name + " » : retirer d'abord " + other.name() + ".");
                }
            }
            List<String> users = usagesOutside(pack, null);
            if (!users.isEmpty()) {
                fail("Votre code utilise encore « " + name + " » — rien n'a été retiré :\n  " + String.join("\n  ", users));
            }
            List<Path> present = installedFiles(pack).stream().filter(f -> !isMigration(f)).map(ROOT::relativize).toList();
            System.out.println("\n  « " + name + " » : " + present.size() + " fichiers supprimés, configuration retirée de "
                    + pack.fragments().stream().map(Fragment::file).distinct().collect(Collectors.joining(", ")));
            present.forEach(f -> System.out.println("    - " + f));
            if (!yes && !yes("Confirmer", false)) {
                System.out.println("Abandon : rien n'a été modifié.");
                return 0;
            }
            uninstall(pack);
            // Un outil interne (redis) part avec le dernier outil qui s'en servait.
            for (String required : pack.requires()) {
                Pack r = pack(required);
                boolean stillUsed = false;
                for (Pack other : allPacks()) if (other.requires().contains(required) && installed(other)) stillUsed = true;
                if (r.hidden() && installed(r) && !stillUsed) uninstall(r);
            }
        }
        System.out.println("\n  Ensuite : ./hexa test");
        return 0;
    }

    static void uninstall(Pack pack) throws IOException {
        for (Path target : installedFiles(pack)) {
            if (isMigration(target)) {
                System.out.println("    = " + ROOT.relativize(target) + "  (migration gardée : peut-être déjà appliquée ; "
                        + "réutilisée si l'outil revient. La supprimer seulement si aucune base ne l'a vue.)");
                continue;
            }
            Files.delete(target);
            Path stop = sourceRootOf(target);
            deleteEmptyParents(target.getParent(), stop);
        }
        for (String file : pack.fragments().stream().map(Fragment::file).distinct().toList()) {
            Path target = ROOT.resolve(file);
            String[] marks = markers(file, pack.name());
            Pattern block = Pattern.compile("(?ms)^[ \\t]*" + Pattern.quote(marks[0]) + "\\n.*?^[ \\t]*" + Pattern.quote(marks[1]) + "\\n");
            Files.writeString(target, block.matcher(Files.readString(target)).replaceAll(""));
        }
    }

    /**
     * Un nom de fichier qui contient {{now}} (une migration) reçoit l'horodatage de l'installation : une migration
     * plus ancienne que celles déjà appliquées serait refusée par Flyway.
     */
    static Path timestamped(Path file) throws IOException {
        if (!file.getFileName().toString().contains("{{now}}")) return file;
        Path dir = ROOT.resolve(file).getParent();
        Pattern same = Pattern.compile(Pattern.quote(file.getFileName().toString()).replace("{{now}}", "\\E\\d{14}\\Q"));
        if (Files.isDirectory(dir)) {
            try (Stream<Path> files = Files.list(dir)) {
                Optional<Path> kept = files.filter(f -> same.matcher(f.getFileName().toString()).matches()).findFirst();
                if (kept.isPresent()) return ROOT.relativize(kept.get());     // l'outil revient : sa migration aussi
            }
        }
        long version = nextMigrationVersion(dir);
        return file.resolveSibling(file.getFileName().toString().replace("{{now}}", Long.toString(version)));
    }

    static boolean isMigration(Path file) {
        return file.getFileName().toString().matches("V\\d{14}__.*\\.sql");
    }

    /** Les fichiers de l'outil présents dans le projet (une migration {{now}} : celle qui porte la même description). */
    static List<Path> installedFiles(Pack pack) throws IOException {
        List<Path> present = new ArrayList<>();
        for (Path file : pack.files()) {
            String name = file.getFileName().toString();
            if (name.contains("{{now}}")) {
                Path dir = ROOT.resolve(file).getParent();
                if (!Files.isDirectory(dir)) continue;
                Pattern p = Pattern.compile(Pattern.quote(name).replace("{{now}}", "\\E\\d{14}\\Q"));
                try (Stream<Path> files = Files.list(dir)) {
                    files.filter(f -> p.matcher(f.getFileName().toString()).matches()).forEach(present::add);
                }
            } else if (Files.exists(ROOT.resolve(file))) {
                present.add(ROOT.resolve(file));
            }
        }
        return present;
    }

    /** Le dossier à ne pas supprimer en remontant : la racine des sources (…/java) ou des ressources, sinon le projet. */
    static Path sourceRootOf(Path file) {
        for (Path p = file.getParent(); p != null && p.startsWith(ROOT); p = p.getParent()) {
            String n = p.getFileName().toString();
            if (n.equals("java") || n.equals("resources")) return p;
        }
        return ROOT;
    }

    /** Les fichiers du projet (hors outil) qui importent une classe de l'outil. */
    // successor : l'outil qui le remplace ; une classe qu'il fournit au même chemin (TestAuthentication…) reste.
    static List<String> usagesOutside(Pack pack, Pack successor) throws IOException {
        // Le code d'un outil n'est pas « votre code » : ses dépendances sont déclarées (requires) et il part avec lui.
        Set<String> own = new java.util.HashSet<>();
        for (Pack any : allPacks()) for (Path f : any.files()) own.add(f.toString());
        List<String> classes = new ArrayList<>();
        for (Path f : pack.files()) {
            if (!f.toString().endsWith(".java")) continue;
            if (successor != null && successor.files().contains(f)) continue;
            Path target = ROOT.resolve(f);
            if (!Files.exists(target)) continue;
            Matcher m = Pattern.compile("(?m)^package ([\\w.]+);").matcher(Files.readString(target));
            if (m.find()) classes.add(m.group(1) + "." + f.getFileName().toString().replace(".java", ""));
        }
        List<String> users = new ArrayList<>();
        for (String module : List.of("domain", "application", "infrastructure", "launcher")) {
            Path src = ROOT.resolve(module + "/src");
            if (!Files.isDirectory(src)) continue;
            try (Stream<Path> walk = Files.walk(src)) {
                for (Path f : walk.filter(p -> p.toString().endsWith(".java")).toList()) {
                    String rel = ROOT.relativize(f).toString();
                    if (own.contains(rel)) continue;
                    String code = Files.readString(f);
                    for (String c : classes) {
                        if (code.contains("import " + c + ";")) {
                            users.add(rel + "  (" + c.substring(c.lastIndexOf('.') + 1) + ")");
                            break;
                        }
                    }
                }
            }
        }
        return users;
    }

    static String[] markers(String file, String name) {
        if (file.endsWith(".yaml") || file.endsWith(".yml")) return new String[]{"# hexa:begin " + name, "# hexa:end " + name};
        if (file.endsWith(".java")) return new String[]{"// hexa:begin " + name, "// hexa:end " + name};
        return new String[]{"<!-- hexa:begin " + name + " -->", "<!-- hexa:end " + name + " -->"};
    }

    static String substitute(String text) throws IOException {
        String rootPom = Files.readString(ROOT.resolve("pom.xml"));
        String artifact = tag(rootPom.substring(rootPom.indexOf("</parent>")), "artifactId");
        return text.replace("{{artifact}}", artifact).replace("{{database}}", artifact.replace('-', '_'));
    }

    // ---------------------------------------------------------------------------------------------- db:use

    static int useDatabase(List<String> args) throws IOException {
        Pack current = installedDatabase();
        String currentName = current == null ? "aucune" : current.name().substring(3);
        if (args.size() != 1 || !DATABASES.contains(args.get(0))) {
            System.out.println("Usage : ./hexa db:use <" + String.join(" | ", DATABASES) + ">   (actuelle : " + currentName + ")");
            return args.isEmpty() ? 0 : 1;
        }
        String wanted = args.get(0);
        if (wanted.equals(currentName)) {
            System.out.println("La base est déjà " + wanted + " : rien à faire.");
            return 0;
        }
        if (current != null) uninstall(current);
        Pack pack = pack("db-" + wanted);
        install(pack);
        System.out.println("\n  Base : " + currentName + " → " + wanted);
        if (pack.header().containsKey("next")) System.out.println("  " + pack.header().get("next"));
        warnAboutLiteralTypes();
        System.out.println("\n  Ensuite : ./hexa test   (les tests fonctionnels tournent sur H2 ; DatabaseSchemaTest vérifie la vraie base si Docker est là)");
        return 0;
    }

    /** Une migration écrite avec des types propres à une base (UUID, TIMESTAMP WITH TIME ZONE…) ne passera pas ailleurs. */
    static void warnAboutLiteralTypes() throws IOException {
        Path dir = ROOT.resolve("launcher/src/main/resources/db/migration");
        if (!Files.isDirectory(dir)) return;
        Pattern literal = Pattern.compile("(?i)\\b(UUID|WITH TIME ZONE|BOOLEAN|DOUBLE PRECISION|BIGINT)\\b");
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".sql")).sorted().toList()) {
                String sql = Files.readString(f).replaceAll("(?m)--.*$", "").replaceAll("\\$\\{\\w+}", "");
                if (literal.matcher(sql).find()) {
                    System.out.println("  ⚠️  " + f.getFileName() + " contient des types propres à une base : préférer ${uuid}, ${instant}, "
                            + "${boolean}, ${double}, ${bigint}, ${integer}, ${text} (docs/OUTILS.md, migrations).");
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------- migration:create

    static int createMigration(List<String> args) throws IOException {
        if (args.size() != 1 || !args.get(0).matches("[a-z0-9_]+")) {
            fail("Usage : ./hexa migration:create <description>   (minuscules, chiffres, _ ; ex. add_phone_to_users)");
        }
        Path dir = ROOT.resolve("launcher/src/main/resources/db/migration");
        Files.createDirectories(dir);
        long version = nextMigrationVersion(dir);
        Path file = dir.resolve("V" + version + "__" + args.get(0) + ".sql");
        Files.writeString(file, """
                -- Une migration appliquée ne se modifie plus : en ajouter une nouvelle (ADR-0005).
                -- Valable sur toutes les bases (./hexa db:use) : identifiants entre guillemets, en minuscules ; types communs
                -- (VARCHAR(n), NUMERIC(p, s), DATE) ou ${uuid} ${instant} ${boolean} ${double} ${bigint} ${integer} ${text}.
                -- Nouvelle table : "created_at", "updated_at", "deleted_at" ${instant} et "created_by", "updated_by" VARCHAR(255) (ADR-0009).

                """);
        System.out.println("  + " + ROOT.relativize(file));
        return 0;
    }

    // ---------------------------------------------------------------------------------------------- index:add

    /**
     * Migration {@code CREATE INDEX} sur la table d'un module, valable sur toutes les bases. Plusieurs champs = un index
     * composé, dans l'ordre donné (le plus filtré d'abord). Les clés étrangères (belongsTo) sont déjà indexées à la création.
     */
    static int addIndex(List<String> args) throws IOException {
        String usage = "Usage : ./hexa index:add <Modèle> <champ>…   ex. index:add Post status createdAt  (index composé, dans l'ordre)";
        if (args.size() < 2) fail(usage);
        String model = args.get(0);
        Path entity;
        try (Stream<Path> files = Files.walk(ROOT.resolve("infrastructure/src/main/java"))) {
            entity = files.filter(f -> f.getFileName().toString().equals(model + "Entity.java")).findFirst().orElse(null);
        }
        if (entity == null) fail("Modèle « " + model + " » introuvable (" + model + "Entity.java dans infrastructure/).");
        String source = Files.readString(entity);
        Matcher t = Pattern.compile("@Table\\(name = \"([^\"]+)\"\\)").matcher(source);
        if (!t.find()) fail("@Table(name = \"…\") introuvable dans " + ROOT.relativize(entity));
        String table = t.group(1);
        // champ Java → colonne : ceux de l'entité, plus ceux d'AuditableEntity si elle en hérite
        Map<String, String> columns = new LinkedHashMap<>();
        if (source.contains("extends AuditableEntity")) {
            columns.put("createdAt", "created_at");
            columns.put("updatedAt", "updated_at");
            columns.put("createdBy", "created_by");
            columns.put("updatedBy", "updated_by");
            columns.put("deletedAt", "deleted_at");
        }
        Matcher c = Pattern.compile("@Column\\(name = \"([^\"]+)\"[^)]*\\)\\s*private \\S+ (\\w+);").matcher(source);
        while (c.find()) columns.put(c.group(2), c.group(1));
        List<String> chosen = new ArrayList<>();
        for (String field : args.subList(1, args.size())) {
            String column = columns.containsKey(field) ? columns.get(field) : columns.containsValue(field) ? field : null;
            if (column == null) fail("Champ « " + field + " » inconnu de " + model + " : " + String.join(", ", columns.keySet()) + ".");
            if (chosen.contains(column)) fail("Champ « " + field + " » donné deux fois.");
            chosen.add(column);
        }
        String name = "idx_" + table + "_" + String.join("_", chosen);
        if (name.length() > 60) name = name.substring(0, 60);   // limite MySQL : 64
        Path dir = ROOT.resolve("launcher/src/main/resources/db/migration");
        Files.createDirectories(dir);
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) {
                if (Files.readString(f).contains("\"" + name + "\"")) fail("L'index « " + name + " » existe déjà (" + f.getFileName() + ").");
            }
        }
        Path file = dir.resolve("V" + nextMigrationVersion(dir) + "__index_" + table + "_" + String.join("_", chosen) + ".sql");
        Files.writeString(file, "-- Index (./hexa index:add). Une migration appliquée ne se modifie plus : en ajouter une nouvelle (ADR-0005).\n"
                + "CREATE INDEX \"" + name + "\" ON \"" + table + "\" (" + chosen.stream().map(col -> "\"" + col + "\"")
                .collect(Collectors.joining(", ")) + ");\n");
        System.out.println("  + " + ROOT.relativize(file));
        return 0;
    }

    // ---------------------------------------------------------------------------------------------- search:index

    /**
     * Recherche {@code ?q=} d'un module par index plein texte : migrations de l'index pour PostgreSQL ({@code GIN} sur
     * {@code to_tsvector}), MySQL et MariaDB ({@code FULLTEXT}), dans db/vendor/&lt;base&gt;/ (seule la base connectée
     * les lit) ; {@code @FullTextSearch} sur l'entité. Les champs sont ceux que la liste cherche déjà ({@code .search(q, …)}).
     */
    static int searchIndex(List<String> args) throws IOException {
        if (args.size() != 1) fail("Usage : ./hexa search:index <Modèle>   ex. search:index Post");
        String model = args.get(0);
        Path entity = findSource("infrastructure", model + "Entity.java");
        Path controller = findSource("application", model + "Controller.java");
        if (entity == null || controller == null) fail("Modèle « " + model + " » introuvable (" + model + "Entity, " + model + "Controller).");
        String source = Files.readString(entity);
        if (source.contains("@FullTextSearch")) fail(model + " a déjà son index plein texte.");
        Matcher t = Pattern.compile("@Table\\(name = \"([^\"]+)\"\\)").matcher(source);
        Matcher search = Pattern.compile("\\.search\\(q, ([^)]+)\\)").matcher(Files.readString(controller));
        Matcher base = Pattern.compile("import ([\\w.]+)\\.AuditableEntity;").matcher(source);
        if (!t.find() || !base.find()) fail(ROOT.relativize(entity) + " : @Table ou AuditableEntity introuvable (modifiée à la main ?).");
        if (!search.find()) fail(model + " n'a pas de recherche ?q= (aucun champ String ou Text).");
        String table = t.group(1);
        List<String> fields = Arrays.stream(search.group(1).split(",\\s*")).map(f -> f.replace("\"", "")).toList();
        Map<String, String> columns = new LinkedHashMap<>();
        Matcher c = Pattern.compile("@Column\\(name = \"([^\"]+)\"[^)]*\\)\\s*private \\S+ (\\w+);").matcher(source);
        while (c.find()) columns.put(c.group(2), c.group(1));
        List<String> chosen = new ArrayList<>();
        for (String field : fields) {
            if (!columns.containsKey(field)) fail("Champ cherché « " + field + " » absent de " + ROOT.relativize(entity) + ".");
            chosen.add("\"" + columns.get(field) + "\"");
        }
        if (chosen.size() > 10) fail("Au plus 10 champs dans un index plein texte (" + chosen.size() + ").");

        String name = "fts_" + table;
        if (name.length() > 60) name = name.substring(0, 60);   // limite MySQL : 64
        String header = "-- Recherche plein texte de " + model + " (./hexa search:index) : les champs de ?q=, dans cet ordre.\n";
        Map<String, String> sql = new LinkedHashMap<>();
        sql.put("postgresql", header + "CREATE INDEX \"" + name + "\" ON \"" + table + "\" USING GIN (to_tsvector('simple', "
                + chosen.stream().map(col -> "coalesce(" + col + ",'')").collect(Collectors.joining(" || ' ' || ")) + "));\n");
        String fulltext = header + "CREATE FULLTEXT INDEX \"" + name + "\" ON \"" + table + "\" (" + String.join(", ", chosen) + ");\n";
        sql.put("mysql", fulltext);
        sql.put("mariadb", fulltext);
        Path migrations = ROOT.resolve("launcher/src/main/resources/db/migration");
        long version = nextMigrationVersion(migrations);
        for (Map.Entry<String, String> e : sql.entrySet()) {
            Path dir = migrations.resolveSibling("vendor/" + e.getKey());
            Files.createDirectories(dir);
            Path file = dir.resolve("V" + version + "__fulltext_" + table + ".sql");
            Files.writeString(file, e.getValue());
            System.out.println("  + " + ROOT.relativize(file));
        }
        Files.writeString(entity, source
                .replaceFirst("(?m)^(import " + Pattern.quote(base.group(1)) + "\\.AuditableEntity;\\n)",
                        "$1import " + Matcher.quoteReplacement(base.group(1)) + ".FullTextSearch;\n")
                .replaceFirst("(?m)^@Entity$", "@FullTextSearch\n@Entity"));
        System.out.println("  ~ " + ROOT.relativize(entity) + "  (@FullTextSearch)");
        System.out.println("\n  ?q= sur " + String.join(", ", fields) + " : mots qui commencent par ceux cherchés, par l'index (PostgreSQL, MySQL,"
                + " MariaDB) ; ailleurs, texte contenu (LIKE). Champs cherchés changés ensuite : nouvel index à écrire.");
        return 0;
    }

    static Path findSource(String module, String fileName) throws IOException {
        try (Stream<Path> files = Files.walk(ROOT.resolve(module).resolve("src/main/java"))) {
            return files.filter(f -> f.getFileName().toString().equals(fileName)).findFirst().orElse(null);
        }
    }

    // ---------------------------------------------------------------------------------------------- ci:use

    /** Les CI : scripts/ci/<ci>/ contient ses fichiers, rangés comme dans le projet (docs/EXPLOITATION.md). */
    static final List<String> CIS = List.of("github", "gitlab");

    static int useCi(List<String> args) throws IOException {
        String choice = args.size() == 1 ? args.get(0) : "";
        if (!CIS.contains(choice) && !choice.equals("none")) fail("Usage : ./hexa ci:use github | gitlab | none");
        for (String ci : CIS) {
            Path templates = ROOT.resolve("scripts/ci/" + ci);
            List<Path> files;
            try (Stream<Path> walk = Files.walk(templates)) {
                files = walk.filter(Files::isRegularFile).map(templates::relativize).sorted().toList();
            }
            for (Path relative : files) {
                Path file = ROOT.resolve(relative.toString());
                if (ci.equals(choice)) {
                    Files.createDirectories(file.getParent());
                    Files.copy(templates.resolve(relative), file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    System.out.println("  + " + relative);
                } else if (Files.deleteIfExists(file)) {
                    System.out.println("  - " + relative);
                    for (Path dir = file.getParent(); !dir.equals(ROOT) && isEmptyDir(dir); dir = dir.getParent()) Files.delete(dir);
                }
            }
        }
        return 0;
    }

    static boolean isEmptyDir(Path dir) throws IOException {
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.findAny().isEmpty();
        }
    }

    /** github / gitlab d'après l'hôte de l'URL du dépôt ; {@code null} si inconnu. */
    static String ciOf(String repo) {
        String host = repo.replaceFirst("^(git@|https://)", "").replaceFirst("[:/].*", "").toLowerCase(Locale.ROOT);
        return host.contains("github") ? "github" : host.contains("gitlab") ? "gitlab" : null;
    }

    // ---------------------------------------------------------------------------------------------- outils

    static List<String> mvnw() {
        return List.of(WINDOWS ? "mvnw.cmd" : "./mvnw");
    }

    static int script(String name, List<String> args) throws IOException, InterruptedException {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        return run(concat(List.of(java, "scripts/" + name), args));
    }

    static int run(List<String> command) throws IOException, InterruptedException {
        return new ProcessBuilder(command).directory(ROOT.toFile()).inheritIO().start().waitFor();
    }

    static String basePackage() throws IOException {
        try (Stream<Path> files = Files.walk(ROOT.resolve("launcher/src/main/java"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).sorted(Comparator.naturalOrder()).toList()) {
                String source = Files.readString(file);
                if (source.contains("@SpringBootApplication")) {
                    Matcher m = Pattern.compile("(?m)^package ([\\w.]+);").matcher(source);
                    if (m.find()) return m.group(1);
                }
            }
        }
        fail("Classe @SpringBootApplication introuvable dans launcher/src/main/java.");
        return null;
    }

    static String tag(String xml, String tag) {
        Matcher m = Pattern.compile("<" + tag + ">([^<]+)</" + tag + ">").matcher(xml);
        if (!m.find()) fail("<" + tag + "> introuvable dans pom.xml.");
        return m.group(1).trim();
    }

    /**
     * Remplace la valeur d'une ligne : groupe 1 = ce qui précède (gardé), groupe 2 optionnel = ce qui suit (gardé).
     * Exactement une occurrence attendue : si le fichier a changé de forme, on s'arrête au lieu de deviner.
     */
    static String once(String text, String regex, String value) {
        Matcher m = Pattern.compile(regex).matcher(text);
        if (!m.find()) fail("application.yaml : motif introuvable (" + regex + ").");
        String suffix = m.groupCount() >= 2 && m.group(2) != null ? m.group(2) : "";
        return text.substring(0, m.start()) + m.group(1) + value + suffix + text.substring(m.end());
    }

    static String ask(String question, String fallback, String regex, String hint) throws IOException {
        while (true) {
            System.out.print("  ? " + question + (fallback.isEmpty() ? "" : " [" + fallback + "]") + " : ");
            String line = IN.readLine();
            if (line == null) System.out.println();
            String answer = line == null || line.isBlank() ? fallback : line.trim();
            if (answer.matches(regex)) return answer;
            if (line == null) fail("Réponse invalide pour « " + question + " » : " + hint);
            System.out.println("    ✗ " + hint);
        }
    }

    static String choose(String question, String... options) throws IOException {
        return ask(question + " (" + String.join(" | ", options) + ")", options[0], String.join("|", options),
                "choisir parmi " + String.join(", ", options));
    }

    static boolean yes(String question, boolean fallback) throws IOException {
        String answer = ask(question + " ? (o/n)", fallback ? "o" : "n", "(?i)o|oui|y|yes|n|non|no", "o ou n");
        return answer.toLowerCase(Locale.ROOT).startsWith("o") || answer.toLowerCase(Locale.ROOT).startsWith("y");
    }

    static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    static void deleteTree(Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    @SafeVarargs
    static <T> List<T> concat(List<T>... lists) {
        List<T> all = new ArrayList<>();
        for (List<T> l : lists) all.addAll(l);
        return all;
    }

    static void fail(String message) {
        System.err.println(message);
        System.exit(1);
    }
}
