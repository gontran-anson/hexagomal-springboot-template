package com.dev.api.common.adapter.mail;

import com.dev.api.common.model.Mail;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** Envoi SMTP réel vers Mailpit (Docker), relu par son API HTTP. */
@Testcontainers(disabledWithoutDocker = true)
class SmtpMailSenderTest {

    @Container
    static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.27").withExposedPorts(1025, 8025);

    @Test
    void sends_through_smtp() throws Exception {
        JavaMailSenderImpl smtp = new JavaMailSenderImpl();
        smtp.setHost(MAILPIT.getHost());
        smtp.setPort(MAILPIT.getMappedPort(1025));

        new SmtpMailSender(smtp, "noreply@example.com").send(new Mail("alice@example.com", "Bonjour", "Lien : https://x/y"));

        String url = "http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + "/api/v1/messages";
        String body = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(url)).build(),
                HttpResponse.BodyHandlers.ofString()).body();
        JsonNode message = JsonMapper.builder().build().readTree(body).at("/messages/0");
        assertThat(message.at("/Subject").asString()).isEqualTo("Bonjour");
        assertThat(message.at("/To/0/Address").asString()).isEqualTo("alice@example.com");
        assertThat(message.at("/From/Address").asString()).isEqualTo("noreply@example.com");
    }
}
