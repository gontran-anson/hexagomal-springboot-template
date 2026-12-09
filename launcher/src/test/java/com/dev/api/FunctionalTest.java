package com.dev.api;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * Socle des tests fonctionnels : l'application entière démarre sur un port aléatoire et on l'appelle
 * en HTTP, exactement comme un client. Aucun mock : on vérifie le câblage réel des quatre modules.
 *
 * Tous les tests partagent le même contexte (donc la même base H2) : ne pas supposer une base vide.
 * Les helpers sont publics : un test peut préparer des données via un autre (ex. {@code UserCrudTest.createOne(this)}).
 */
// Base H2 et outils en mémoire : src/test/resources/config/application.yaml.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class FunctionalTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper json;

    /** {@code body} vaut {@code null} si la réponse est vide (ex. 204) ou n'est pas du JSON. */
    public record Reply(int status, HttpResponse<String> raw, JsonNode body) {}

    public Reply get(String path) throws Exception {
        return send(request(path).GET());
    }

    /** Requête JSON. {@code jsonBody} peut être {@code null} (ex. DELETE). */
    public Reply send(String method, String path, String jsonBody) throws Exception {
        return send(request(path)
                .header("Content-Type", "application/json")
                .method(method, jsonBody == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(jsonBody)));
    }

    // hexa:anchor members

    public HttpRequest.Builder request(String path) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url(path)));
        // hexa:anchor request
        return request;
    }

    public String url(String path) {
        return "http://localhost:" + port + path;
    }

    public Reply send(HttpRequest.Builder request) throws Exception {
        HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
        String type = response.headers().firstValue("Content-Type").orElse("");
        JsonNode body = type.contains("json") && !response.body().isBlank() ? json.readTree(response.body()) : null;
        return new Reply(response.statusCode(), response, body);
    }

    public JsonNode json(String text) {
        return json.readTree(text);
    }
}
