package com.dev.api.auth;

import com.dev.api.FunctionalTest;
import com.dev.api.common.adapter.mail.InMemoryMailbox;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpRequest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Jetons des tests fonctionnels, fournisseur local (auth-local) : vraie connexion par {@code POST /auth/login}.
 * L'administrateur vient de la configuration de test ({@code app.auth.admin.email}, {@code app.auth.local.admin-password}).
 */
public final class TestAuthentication {

    public static final String ADMIN_EMAIL = "admin@test.local";
    public static final String ADMIN_PASSWORD = "Admin-Password-123";
    public static final String PASSWORD = "correct horse battery";

    /** Un jeton par application démarrée (port) : la connexion n'est faite qu'une fois. */
    private static final Map<String, String> ADMIN_TOKENS = new ConcurrentHashMap<>();

    private TestAuthentication() {}

    public static String adminToken(FunctionalTest api) {
        return ADMIN_TOKENS.computeIfAbsent(api.url(""), url -> login(api, ADMIN_EMAIL, ADMIN_PASSWORD).get("accessToken").asString());
    }

    /** Un compte créé par l'administrateur (profil {@code user}), connecté : son jeton d'accès. */
    public static String userToken(FunctionalTest api, String email) {
        try {
            String admin = adminToken(api);
            FunctionalTest.Reply created = api.send(jsonPost(api, "/accounts", """
                    {"email": "%s", "displayName": "Test", "profiles": ["user"]}""".formatted(email)).header("Authorization", "Bearer " + admin));
            assertThat(created.status()).as(created.raw().body()).isEqualTo(201);
            FunctionalTest.Reply reset = api.send(jsonPost(api, "/auth/reset-password", """
                    {"token": "%s", "password": "%s"}""".formatted(linkToken(api, email), PASSWORD)));
            assertThat(reset.status()).as(reset.raw().body()).isEqualTo(204);
            return login(api, email, PASSWORD).get("accessToken").asString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code POST /auth/login}, sans jeton ; le corps de la réponse (200 attendu). */
    public static JsonNode login(FunctionalTest api, String email, String password) {
        try {
            FunctionalTest.Reply reply = api.send(jsonPost(api, "/auth/login", """
                    {"email": "%s", "password": "%s"}""".formatted(email, password)));
            assertThat(reply.status()).as(reply.raw().body()).isEqualTo(200);
            return reply.body();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Le jeton du dernier lien envoyé par e-mail à {@code email}. */
    public static String linkToken(FunctionalTest api, String email) {
        String text = api.bean(InMemoryMailbox.class).lastTo(email).orElseThrow().text();
        Matcher m = Pattern.compile("token=(\\S+)").matcher(text);
        assertThat(m.find()).as(text).isTrue();
        return m.group(1);
    }

    /** Requête JSON POST qui ne passe pas par {@code request()} : aucun jeton ajouté. */
    public static HttpRequest.Builder jsonPost(FunctionalTest api, String path, String body) {
        return HttpRequest.newBuilder(URI.create(api.url(path))).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
    }
}
