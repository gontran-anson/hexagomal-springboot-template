package com.dev.api.auth;

import com.dev.api.FunctionalTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.net.URI;
import java.net.http.HttpRequest;
import java.util.List;
import java.util.UUID;

import static com.dev.api.auth.TestAuthentication.PASSWORD;
import static com.dev.api.auth.TestAuthentication.jsonPost;
import static org.assertj.core.api.Assertions.assertThat;

/** Mode navigateur : jetons en cookies HttpOnly, requêtes qui modifient protégées contre le CSRF. */
@TestPropertySource(properties = {"app.auth.cookie.enabled=true", "app.auth.cookie.secure=false"})
class CookieAuthenticationTest extends FunctionalTest {

    private static String cookie(List<String> setCookies, String name) {
        return setCookies.stream().filter(c -> c.startsWith(name + "=")).findFirst().orElseThrow();
    }

    private static String value(String setCookie) {
        return setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
    }

    @Test
    void tokens_travel_in_http_only_cookies_and_writes_need_the_csrf_token() throws Exception {
        String email = "cookie-" + UUID.randomUUID() + "@example.com";
        send(jsonPost(this, "/auth/register", """
                {"email": "%s", "password": "%s"}""".formatted(email, PASSWORD)));
        send(jsonPost(this, "/auth/verify-email", """
                {"token": "%s"}""".formatted(TestAuthentication.linkToken(this, email))));

        Reply login = send(jsonPost(this, "/auth/login", """
                {"email": "%s", "password": "%s"}""".formatted(email, PASSWORD)));
        assertThat(login.status()).as(login.raw().body()).isEqualTo(200);
        assertThat(login.body().get("accessToken").isNull()).as("not readable by the page").isTrue();
        List<String> setCookies = login.raw().headers().allValues("Set-Cookie");
        String access = cookie(setCookies, "access_token");
        assertThat(access).contains("HttpOnly", "SameSite=Strict", "Path=/");
        assertThat(cookie(setCookies, "refresh_token")).contains("HttpOnly", "Path=/auth");

        String cookies = "access_token=" + value(access);
        anonymous();
        Reply me = send(request("/me").header("Cookie", cookies).GET());
        assertThat(me.status()).isEqualTo(200);

        Reply withoutCsrf = send(request("/auth/logout").header("Cookie", cookies).POST(HttpRequest.BodyPublishers.noBody()));
        assertThat(withoutCsrf.status()).isEqualTo(403);

        String xsrf = me.raw().headers().allValues("Set-Cookie").stream().filter(c -> c.startsWith("XSRF-TOKEN="))
                .map(CookieAuthenticationTest::value).findFirst()
                .orElseThrow(() -> new AssertionError("XSRF-TOKEN cookie expected: " + me.raw().headers().map()));
        Reply logout = send(HttpRequest.newBuilder(URI.create(url("/auth/logout")))
                .header("Cookie", cookies + "; XSRF-TOKEN=" + xsrf).header("X-XSRF-TOKEN", xsrf)
                .POST(HttpRequest.BodyPublishers.noBody()));
        assertThat(logout.status()).as(logout.raw().body()).isEqualTo(204);
        assertThat(cookie(logout.raw().headers().allValues("Set-Cookie"), "access_token")).contains("Max-Age=0");
    }
}
