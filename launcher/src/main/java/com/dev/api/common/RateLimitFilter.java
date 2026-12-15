package com.dev.api.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Limite de débit : au plus {@code app.rate-limit.per-minute} requêtes par minute et par appelant (le compte connecté,
 * sinon l'adresse IP) ; au-delà, 429 et {@code Retry-After}. {@code 0} : pas de limite.
 *
 * Compté <b>par instance</b>, en mémoire : un garde-fou contre un client qui s'emballe. Une limite globale (toutes
 * instances, par clé d'API, par offre) se pose à l'entrée : passerelle d'API, ingress, CDN (docs/EXPLOITATION.md).
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)   // après la sécurité (l'appelant est connu), avant Idempotency-Key
public class RateLimitFilter extends OncePerRequestFilter {

    private final int perMinute;
    private final Clock clock;
    // ponytail: fenêtre fixe d'une minute (un client peut faire 2× la limite à cheval sur deux minutes) ; fenêtre
    // glissante ou seau à jetons si ce pic gêne
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    @Autowired
    public RateLimitFilter(@Value("${app.rate-limit.per-minute:0}") int perMinute) {
        this(perMinute, Clock.systemUTC());
    }

    RateLimitFilter(int perMinute, Clock clock) {
        this.perMinute = perMinute;
        this.clock = clock;
    }

    private record Window(long minute, AtomicInteger count) {}

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return perMinute <= 0;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long now = clock.millis();
        long minute = now / 60_000;
        Principal caller = request.getUserPrincipal();
        String key = caller != null ? "account:" + caller.getName() : "ip:" + request.getRemoteAddr();
        Window window = windows.compute(key, (k, w) -> w == null || w.minute() != minute ? new Window(minute, new AtomicInteger()) : w);
        int count = window.count().incrementAndGet();
        response.setHeader("RateLimit-Limit", Integer.toString(perMinute));
        response.setHeader("RateLimit-Remaining", Integer.toString(Math.max(0, perMinute - count)));
        if (count > perMinute) {
            long retryAfter = Math.max(1, ((minute + 1) * 60_000 - now + 999) / 1000);
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getOutputStream().write(("{\"type\":\"about:blank\",\"title\":\"Too Many Requests\",\"status\":429,"
                    + "\"detail\":\"Rate limit of " + perMinute + " requests per minute exceeded\",\"instance\":\""
                    + request.getRequestURI().replace("\"", "") + "\"}").getBytes(StandardCharsets.UTF_8));
            return;
        }
        chain.doFilter(request, response);
    }

    /** Oublie les minutes passées. */
    @Scheduled(fixedDelay = 60_000)
    void forgetPastMinutes() {
        long minute = clock.millis() / 60_000;
        windows.values().removeIf(w -> w.minute() < minute);
    }
}
