package com.dev.api.common;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Exploitation (docs/EXPLOITATION.md) : chaque réponse porte {@code X-Trace-Id}, l'identifiant de sa trace,
 * le même que dans les logs ({@code traceId}) et chez le collecteur OpenTelemetry. Un client qui le cite permet
 * de retrouver la requête. La trace elle-même suit le standard W3C ({@code traceparent}) d'un service à l'autre.
 */
@Configuration
public class ObservabilityConfiguration {

    public static final String TRACE_ID_HEADER = "X-Trace-Id";

    @Bean
    FilterRegistrationBean<Filter> traceIdHeader(Tracer tracer) {
        Filter filter = (request, response, chain) -> {
            Span span = tracer.currentSpan();
            if (span != null) ((HttpServletResponse) response).setHeader(TRACE_ID_HEADER, span.context().traceId());
            chain.doFilter(request, response);
        };
        FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);   // après l'observation HTTP, qui ouvre la trace
        return registration;
    }
}
