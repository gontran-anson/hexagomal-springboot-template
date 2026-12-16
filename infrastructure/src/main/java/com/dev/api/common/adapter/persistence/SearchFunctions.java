package com.dev.api.common.adapter.persistence;

import jakarta.persistence.criteria.CriteriaBuilder;
import org.hibernate.boot.model.FunctionContributions;
import org.hibernate.boot.model.FunctionContributor;
import org.hibernate.dialect.Dialect;
import org.hibernate.dialect.MySQLDialect;
import org.hibernate.dialect.PostgreSQLDialect;
import org.hibernate.query.sqm.NodeBuilder;
import org.hibernate.type.BasicType;
import org.hibernate.type.StandardBasicTypes;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Fonctions SQL de la recherche ({@code ?q=}), enregistrées auprès d'Hibernate (META-INF/services).
 *
 * <ul>
 *   <li>{@code search_lower(x)} : {@code lower(x)}, y compris sur un texte long (CLOB, TEXT…) que la fonction
 *       {@code lower} d'Hibernate refuse ; toutes les bases l'acceptent.</li>
 *   <li>{@code search_match_<n>(champ1…champn, termes)} : vrai si l'index plein texte de ces champs contient des mots
 *       qui commencent par les termes ({@link #terms}) — PostgreSQL ({@code to_tsvector}) et MySQL / MariaDB
 *       ({@code MATCH … AGAINST}) seulement ({@link #style}).</li>
 * </ul>
 */
public class SearchFunctions implements FunctionContributor {

    /** Champs cherchés ensemble, au plus. */
    static final int MAX_FIELDS = 10;

    /** Syntaxe plein texte de la base : aucune (LIKE), PostgreSQL, MySQL / MariaDB. */
    enum Style { NONE, POSTGRESQL, MYSQL }

    static Style style(Dialect dialect) {
        return dialect instanceof PostgreSQLDialect ? Style.POSTGRESQL : dialect instanceof MySQLDialect ? Style.MYSQL : Style.NONE;
    }

    /** La syntaxe de la base de cette requête (chaque EntityManagerFactory a la sienne). */
    static Style style(CriteriaBuilder cb) {
        return cb instanceof NodeBuilder nodes ? style(nodes.getQueryEngine().getDialect()) : Style.NONE;
    }

    @Override
    public void contributeFunctions(FunctionContributions functions) {
        BasicType<String> string = functions.getTypeConfiguration().getBasicTypeRegistry().resolve(StandardBasicTypes.STRING);
        BasicType<Boolean> bool = functions.getTypeConfiguration().getBasicTypeRegistry().resolve(StandardBasicTypes.BOOLEAN);
        functions.getFunctionRegistry().registerPattern("search_lower", "lower(?1)", string);

        Style style = style(functions.getDialect());
        for (int n = 1; n <= MAX_FIELDS; n++) {
            String pattern = switch (style) {
                case POSTGRESQL -> "(to_tsvector('simple', " + document(n) + ") @@ to_tsquery('simple', ?" + (n + 1) + "))";
                case MYSQL -> "(match(" + args(n, "?%d", ", ") + ") against(?" + (n + 1) + " in boolean mode) > 0)";
                case NONE -> null;
            };
            if (pattern != null) functions.getFunctionRegistry().registerPattern("search_match_" + n, pattern, bool);
        }
    }

    /** PostgreSQL : le texte indexé, {@code coalesce(?1,'') || ' ' || coalesce(?2,'')} — même expression que l'index. */
    static String document(int n) {
        return args(n, "coalesce(?%d,'')", " || ' ' || ");
    }

    private static String args(int n, String format, String separator) {
        return IntStream.rangeClosed(1, n).mapToObj(format::formatted).collect(Collectors.joining(separator));
    }

    /**
     * Les termes de {@code text}, dans la syntaxe de la base : chaque mot doit commencer un mot indexé
     * ({@code exam:* & ple:*}, {@code +exam* +ple*}). Lettres et chiffres seulement (pas d'opérateur injecté) ;
     * {@code null} s'il n'en reste aucun.
     */
    static String terms(String text, Style style) {
        String[] words = Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")).filter(w -> !w.isEmpty()).toArray(String[]::new);
        if (words.length == 0) return null;
        return style == Style.POSTGRESQL ? Arrays.stream(words).map(w -> w + ":*").collect(Collectors.joining(" & "))
                : Arrays.stream(words).map(w -> "+" + w + "*").collect(Collectors.joining(" "));
    }
}
