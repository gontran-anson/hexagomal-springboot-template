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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
                                                    Référence : un type = un modèle existant (author:User). Option --plural=People
              module:remove <Modèle> [--yes]        Retire un module (refusé s'il est encore référencé)
              migration:create <description>        Crée une migration SQL vide    ex. migration:create add_phone_to_users
              repo:set <URL git>                    Change l'URL du dépôt partout  ex. repo:set git@github.com:acme/orders-api.git
              dev                                   Lance l'API (http://localhost:8080, doc : /docs)
              test                                  ./mvnw verify (tests + règles d'architecture)
              generator:verify                      Vérifie le générateur de bout en bout (après l'avoir modifié)
            """;

    public static void main(String[] args) throws Exception {
        if (!Files.exists(ROOT.resolve("domain/pom.xml")) || !Files.isDirectory(ROOT.resolve("launcher"))) {
            fail("À lancer depuis la racine du projet.");
        }
        if (args.length == 0 || Set.of("help", "-h", "--help").contains(args[0])) {
            System.out.print(HELP);
            return;
        }
        List<String> rest = Arrays.asList(args).subList(1, args.length);
        int code = switch (args[0]) {
            case "init" -> init();
            case "module:create" -> script("GenerateModule.java", rest);
            case "module:remove" -> script("GenerateModule.java", concat(List.of("--remove"), rest));
            case "migration:create" -> createMigration(rest);
            case "repo:set" -> script("SetRepository.java", rest);
            case "dev" -> run(concat(mvnw(), List.of("-q", "-pl", "launcher", "-am", "spring-boot:run")));
            case "test" -> run(concat(mvnw(), List.of("verify")));
            case "generator:verify" -> run(List.of("bash", "scripts/verify-generator.sh"));
            default -> {
                System.err.println("Commande inconnue « " + args[0] + " ».\n");
                System.err.print(HELP);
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
        String storage = choose("Stockage des fichiers", "local", "s3");
        String cache = choose("Cache", "memory", "redis");
        String lock = choose("Verrous", "memory", "redis");
        String messaging = choose("Messages", "memory", "rabbitmq");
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
                    drivers   stockage=%s  cache=%s  verrous=%s  messages=%s
                    module    %s
                    git       %s
                %n""", name, group, pkg, title, repo.isEmpty() ? "(plus tard)" : repo, storage, cache, lock, messaging,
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

        // 3. Configuration : nom, base H2, bucket, titre de la doc, drivers.
        Path yaml = ROOT.resolve("launcher/src/main/resources/application.yaml");
        String config = Files.readString(yaml);
        config = once(config, "(?m)^(  application:\\n    name: )\\S+", name);
        config = once(config, "(jdbc:h2:mem:)[^;]+", name);
        config = once(config, "(?m)^(      bucket: )\\S+", name);
        config = once(config, "(?m)^(    title: ).*?(\\s+#.*)?$", "\"" + title + "\"");
        config = once(config, "(?m)^(  page-title: ).*$", "\"" + title + " — documentation\"");
        for (Map.Entry<String, String> d : Map.of("storage", storage, "cache", cache, "lock", lock, "messaging", messaging).entrySet()) {
            config = once(config, "(?m)^(  " + d.getKey() + ":\\n    driver: )\\w+", d.getValue());
        }
        Files.writeString(yaml, config);

        // 4. Dépôt git.
        if (!repo.isEmpty() && script("SetRepository.java", List.of(repo)) != 0) return 1;
        if (resetGit) {
            deleteTree(ROOT.resolve(".git"));
            run(List.of("git", "init", "-q", "-b", "main"));
            if (!repo.isEmpty()) run(List.of("git", "remote", "add", "origin", repo));
        }

        // 5. create.sh ne sert qu'à créer un projet depuis le template : inutile dans le projet créé.
        Files.deleteIfExists(ROOT.resolve("create.sh"));

        // 6. Premier module.
        if (!module.isEmpty() && script("GenerateModule.java", List.of(module.split("\\s+"))) != 0) return 1;

        System.out.printf("""

                  ✓ Projet « %s » prêt.

                    ./hexa dev        lancer l'API  → http://localhost:8080/docs
                    ./hexa test       tout vérifier
                    ./hexa            toutes les commandes
                %s%n""", name, needsServices(storage, cache, lock, messaging)
                ? "\n    Drivers réels choisis : démarrer les services en local avec  docker compose -f compose.dev.yaml up -d\n"
                : "");
        return 0;
    }

    static boolean needsServices(String... drivers) {
        return !Set.of("local", "memory").containsAll(List.of(drivers));
    }

    static void movePackage(String from, String to) throws IOException {
        for (String module : List.of("domain", "application", "infrastructure", "launcher")) {
            for (String scope : List.of("main", "test")) {
                Path java = ROOT.resolve(module + "/src/" + scope + "/java");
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
        String n = file.getFileName().toString();
        int dot = n.lastIndexOf('.');
        return dot > 0 && TEXT.contains(n.substring(dot + 1));
    }

    // ---------------------------------------------------------------------------------------------- migration:create

    static int createMigration(List<String> args) throws IOException {
        if (args.size() != 1 || !args.get(0).matches("[a-z0-9_]+")) {
            fail("Usage : ./hexa migration:create <description>   (minuscules, chiffres, _ ; ex. add_phone_to_users)");
        }
        Path dir = ROOT.resolve("launcher/src/main/resources/db/migration");
        Files.createDirectories(dir);
        // Horodatage strictement supérieur à toute migration existante (deux créations dans la même seconde).
        long version = Long.parseLong(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")));
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) {
                Matcher m = Pattern.compile("V(\\d{14})__.*\\.sql").matcher(f.getFileName().toString());
                if (m.matches()) version = Math.max(version, Long.parseLong(m.group(1)) + 1);
            }
        }
        Path file = dir.resolve("V" + version + "__" + args.get(0) + ".sql");
        Files.writeString(file, """
                -- Une migration appliquée ne se modifie plus : en ajouter une nouvelle (ADR-0005).
                -- SQL portable H2 ⇄ PostgreSQL : identifiants entre guillemets, en minuscules.
                -- Nouvelle table : colonnes "created_at", "updated_at", "deleted_at" TIMESTAMP(6) WITH TIME ZONE (ADR-0009).

                """);
        System.out.println("  + " + ROOT.relativize(file));
        return 0;
    }

    // ---------------------------------------------------------------------------------------------- outils

    static List<String> mvnw() {
        return List.of(WINDOWS ? "mvnw.cmd" : "./mvnw");
    }

    static int script(String name, List<String> args) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        return run(concat(List.of(java, "scripts/" + name), args));
    }

    static int run(List<String> command) throws Exception {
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
