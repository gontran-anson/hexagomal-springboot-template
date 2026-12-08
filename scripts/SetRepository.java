import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Remplace l'URL du dépôt git du projet partout où elle apparaît (pom.xml, README, docs…).
 *
 *   java scripts/SetRepository.java git@github.com:acme/orders-api.git
 *   java scripts/SetRepository.java https://gitlab.com/acme/orders-api.git
 *
 * L'URL actuelle est lue dans le pom.xml racine (balise scm). Les deux formes, SSH (git@hôte:chemin.git) et
 * HTTPS (https://hôte/chemin), sont remplacées. À lancer depuis la racine du projet.
 */
public class SetRepository {

    record Repo(String host, String path) {
        String ssh() { return "git@" + host + ":" + path + ".git"; }
        String https() { return "https://" + host + "/" + path; }
    }

    static final Pattern SSH = Pattern.compile("git@([^:/\\s]+):([\\w.\\-/]+?)(?:\\.git)?/?");
    static final Pattern HTTPS = Pattern.compile("https://([^/\\s]+)/([\\w.\\-/]+?)(?:\\.git)?/?");
    static final Set<String> SKIPPED_DIRS = Set.of(".git", "target", "node_modules", ".idea", ".mvn");
    static final Set<String> TEXT = Set.of("md", "xml", "yaml", "yml", "java", "sh", "properties", "txt", "json", "sql");

    public static void main(String[] args) throws IOException {
        if (args.length != 1) fail("Usage : java scripts/SetRepository.java <URL git>  (ex. git@github.com:acme/orders-api.git)");
        Path root = Path.of("").toAbsolutePath();
        Path pom = root.resolve("pom.xml");
        if (!Files.exists(pom) || !Files.isDirectory(root.resolve("launcher"))) fail("À lancer depuis la racine du projet.");

        Matcher current = Pattern.compile("<developerConnection>scm:git:([^<]+)</developerConnection>").matcher(Files.readString(pom));
        if (!current.find()) fail("Balise <scm><developerConnection> introuvable dans pom.xml.");
        Repo from = parse(current.group(1).trim());
        Repo to = parse(args[0].trim());
        if (from.equals(to)) {
            System.out.println("Le dépôt est déjà " + to.ssh() + " : rien à faire.");
            return;
        }

        // Ordre : les formes les plus longues d'abord (.git avant sans .git).
        Map<String, String> replacements = new LinkedHashMap<>();
        replacements.put(from.ssh(), to.ssh());
        replacements.put(from.https() + ".git", to.https() + ".git");
        replacements.put(from.https(), to.https());

        List<Path> changed = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(Files::isRegularFile).filter(f -> isText(root, f)).toList()) {
                String content;
                try {
                    content = Files.readString(file);
                } catch (MalformedInputException binary) {
                    continue;
                }
                String updated = content;
                for (Map.Entry<String, String> r : replacements.entrySet()) updated = updated.replace(r.getKey(), r.getValue());
                if (!updated.equals(content)) {
                    Files.writeString(file, updated);
                    changed.add(root.relativize(file));
                }
            }
        }

        System.out.println("Dépôt : " + from.ssh() + "  →  " + to.ssh());
        changed.forEach(f -> System.out.println("  ~ " + f));
        if (Files.isDirectory(root.resolve(".git"))) {
            System.out.println("\nPour pousser vers le nouveau dépôt :  git remote set-url origin " + to.ssh());
        }
    }

    static Repo parse(String url) {
        for (Pattern p : List.of(SSH, HTTPS)) {
            Matcher m = p.matcher(url);
            if (m.matches()) return new Repo(m.group(1), m.group(2));
        }
        fail("URL de dépôt non reconnue : « " + url + " ». Attendu : git@hôte:groupe/projet.git ou https://hôte/groupe/projet");
        return null;
    }

    static boolean isText(Path root, Path file) {
        Path relative = root.relativize(file);
        if (relative.getName(0).toString().equals("storage")) return false;   // fichiers uploadés (driver local), pas le package adapter/storage
        for (Path part : relative) if (SKIPPED_DIRS.contains(part.toString())) return false;
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 && TEXT.contains(name.substring(dot + 1));
    }

    static void fail(String message) {
        System.err.println(message);
        System.exit(1);
    }
}
