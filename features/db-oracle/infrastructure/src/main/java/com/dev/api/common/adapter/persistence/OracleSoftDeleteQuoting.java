package com.dev.api.common.adapter.persistence;

import org.hibernate.resource.jdbc.spi.StatementInspector;

import java.util.regex.Pattern;

/**
 * Oracle : remet les guillemets autour de {@code deleted_at} dans le SQL envoyé.
 * Hibernate écrit la colonne de {@code @SoftDelete} sans guillemets (même avec {@code globally_quoted_identifiers}) ;
 * Oracle la lit alors {@code DELETED_AT}, alors que les migrations créent {@code "deleted_at"}. Couvre aussi les
 * requêtes natives écrites {@code deleted_at IS NULL}. Les autres bases ignorent la casse : rien à faire.
 */
public final class OracleSoftDeleteQuoting implements StatementInspector {

    private static final Pattern UNQUOTED = Pattern.compile("(?<![\"\\w])deleted_at(?![\"\\w])", Pattern.CASE_INSENSITIVE);

    @Override
    public String inspect(String sql) {
        return UNQUOTED.matcher(sql).replaceAll("\"deleted_at\"");
    }
}
