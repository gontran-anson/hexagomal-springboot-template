package com.dev.api.common;

import com.dev.api.common.adapter.persistence.IdempotencyKeyEntity;
import com.dev.api.common.adapter.persistence.IdempotencyKeySpringDataRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * {@code Idempotency-Key} sur {@code POST} et {@code PATCH} : un client qui renvoie la même requête avec la même clé
 * (réseau coupé avant la réponse) reçoit la réponse de la première, sans qu'elle soit exécutée deux fois.
 *
 * La clé vaut pour un appelant (compte connecté), une méthode et une URL ; elle est gardée {@link #TTL}.
 * Même clé, autre corps → 422 ; même clé pendant le traitement de la première → 409.
 * Seule une réponse 2xx est gardée : après une erreur, la même clé exécute à nouveau la requête.
 * Hors champ : les envois de fichiers ({@code multipart/*}), dont le corps n'est pas mis en mémoire.
 */
@Component
public class IdempotencyFilter extends OncePerRequestFilter {

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAYED = "Idempotent-Replayed";
    static final Duration TTL = Duration.ofHours(24);
    /** Une requête « en cours » plus vieille que ça a été abandonnée (instance arrêtée) : la clé est libérée. */
    private static final Duration ABANDONED = Duration.ofMinutes(5);

    private final IdempotencyKeySpringDataRepository keys;
    private final JsonMapper json;

    public IdempotencyFilter(IdempotencyKeySpringDataRepository keys, JsonMapper json) {
        this.keys = keys;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String method = request.getMethod();
        String type = request.getContentType();
        return request.getHeader(HEADER) == null
                || !(method.equals("POST") || method.equals("PATCH"))
                || (type != null && type.startsWith("multipart/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader(HEADER);
        if (key.isBlank() || key.length() > 255) {
            problem(request, response, HttpStatus.BAD_REQUEST, HEADER + " must be 1 to 255 characters");
            return;
        }
        byte[] body = request.getInputStream().readAllBytes();
        Principal caller = request.getUserPrincipal();
        String id = sha256((caller == null ? "" : caller.getName()) + "\n" + request.getMethod() + " "
                + request.getRequestURI() + "?" + request.getQueryString() + "\n" + key);
        String fingerprint = sha256(body);
        Instant now = Instant.now();

        Optional<IdempotencyKeyEntity> previous = keys.findById(id);
        if (previous.isPresent()) {
            IdempotencyKeyEntity p = previous.get();
            boolean expired = p.createdAt().isBefore(now.minus(TTL))
                    || (p.status() == null && p.createdAt().isBefore(now.minus(ABANDONED)));
            if (!expired) {
                if (!p.fingerprint().equals(fingerprint)) {
                    problem(request, response, HttpStatus.UNPROCESSABLE_CONTENT, HEADER + " already used for a different request");
                } else if (p.status() == null) {
                    problem(request, response, HttpStatus.CONFLICT, "A request with this " + HEADER + " is still in progress");
                } else {
                    replay(p, response);
                }
                return;
            }
            keys.delete(p);
        }

        IdempotencyKeyEntity claim = new IdempotencyKeyEntity(id, fingerprint, now);
        try {
            keys.saveAndFlush(claim);
        } catch (DataIntegrityViolationException e) {   // une requête jumelle vient de la prendre
            problem(request, response, HttpStatus.CONFLICT, "A request with this " + HEADER + " is still in progress");
            return;
        }

        ContentCachingResponseWrapper recorded = new ContentCachingResponseWrapper(response);
        boolean kept = false;
        try {
            chain.doFilter(new BufferedRequest(request, body), recorded);
            int status = recorded.getStatus();
            if (status >= 200 && status < 300) {
                claim.complete(status, recorded.getContentType(), recorded.getHeader(HttpHeaders.LOCATION),
                        recorded.getHeader(HttpHeaders.ETAG), new String(recorded.getContentAsByteArray(), StandardCharsets.UTF_8));
                keys.save(claim);
                kept = true;
            }
        } finally {
            if (!kept) keys.deleteById(id);
            recorded.copyBodyToResponse();
        }
    }

    /** Les clés expirées : supprimées toutes les heures (chaque instance le fait, sans gêne). */
    @Scheduled(fixedDelay = 1, timeUnit = java.util.concurrent.TimeUnit.HOURS, initialDelay = 1)
    void purgeExpired() {
        keys.deleteCreatedBefore(Instant.now().minus(TTL));
    }

    private static void replay(IdempotencyKeyEntity p, HttpServletResponse response) throws IOException {
        response.setStatus(p.status());
        if (p.contentType() != null) response.setContentType(p.contentType());
        if (p.location() != null) response.setHeader(HttpHeaders.LOCATION, p.location());
        if (p.etag() != null) response.setHeader(HttpHeaders.ETAG, p.etag());
        response.setHeader(REPLAYED, "true");
        if (p.body() != null) response.getOutputStream().write(p.body().getBytes(StandardCharsets.UTF_8));
    }

    /** Erreur au format RFC 9457, comme celles des contrôleurs (ce filtre passe avant eux). */
    private void problem(HttpServletRequest request, HttpServletResponse response, HttpStatus status, String detail)
            throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", status.getReasonPhrase());
        body.put("status", status.value());
        body.put("detail", detail);
        body.put("instance", request.getRequestURI());
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getOutputStream().write(json.writeValueAsBytes(body));
    }

    private static String sha256(String text) {
        return sha256(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // SHA-256 est garanti par la JVM
        }
    }

    /** La requête, avec son corps déjà lu (pour l'empreinte) relisible par le contrôleur. */
    private static final class BufferedRequest extends HttpServletRequestWrapper {

        private final byte[] body;

        BufferedRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                public int read() { return in.read(); }
                public int read(byte[] b, int off, int len) { return in.read(b, off, len); }
                public boolean isFinished() { return in.available() == 0; }
                public boolean isReady() { return true; }
                public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException(); }
            };
        }

        @Override
        public java.io.BufferedReader getReader() {
            return new java.io.BufferedReader(new java.io.InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
