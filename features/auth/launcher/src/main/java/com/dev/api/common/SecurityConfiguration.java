package com.dev.api.common;

import com.dev.api.auth.controller.AuthCookies;
import com.dev.api.auth.controller.TokenAuthenticationFilter;
import com.dev.api.auth.model.AuthenticatedAccount;
import com.dev.api.auth.port.api.AuthenticationServicePort;
import com.dev.api.common.exception.ForbiddenException;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.AuditorAware;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.server.PathContainer;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Sécurité HTTP (outil auth) : sans état, chaque requête porte son jeton.
 * <ul>
 *   <li>{@code app.auth.public-paths} : accessibles sans jeton ; tout le reste demande un compte connecté.</li>
 *   <li>Droits fins : {@code @PreAuthorize("hasAuthority('post:read')")} sur la méthode du contrôleur.</li>
 *   <li>401 (pas de jeton valide) et 403 (droit manquant, compte désactivé) au format ProblemDetail, comme les autres erreurs.</li>
 *   <li>Cookies ({@code app.auth.cookie.enabled}) : protection CSRF des requêtes authentifiées par cookie
 *       (en-tête {@code X-XSRF-TOKEN} = cookie {@code XSRF-TOKEN}, comme le font Angular et axios).</li>
 *   <li>CORS : {@code app.auth.cors.allowed-origins}.</li>
 * </ul>
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfiguration {

    private static final String BEARER = "bearer";
    private static final String COOKIE = "cookie";
    private static final Set<HttpMethod> SAFE = Set.of(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS, HttpMethod.TRACE);

    private final List<String> publicPaths;

    SecurityConfiguration(Environment environment) {
        this.publicPaths = Binder.get(environment).bind("app.auth.public-paths", Bindable.listOf(String.class)).orElse(List.of());
    }

    /**
     * Endpoints de gestion (sondes, métriques : /actuator/…), servis sur le port de gestion seulement
     * ({@code management.server.port}) : ouverts, car ce port n'est jamais exposé publiquement (docs/EXPLOITATION.md).
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain managementFilterChain(HttpSecurity http) throws Exception {
        return http.securityMatcher(EndpointRequest.toAnyEndpoint())
                .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AuthenticationServicePort authentication, AuthCookies cookies,
                                            JsonMapper json) throws Exception {
        http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .headers(h -> h.frameOptions(f -> f.sameOrigin()))          // console H2 (dev)
                .cors(c -> {})
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((request, response, ex) -> unauthenticated(request, response, json))
                        .accessDeniedHandler((request, response, ex) ->
                                problem(request, response, json, HttpStatus.FORBIDDEN, "access denied")))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(publicPaths.toArray(String[]::new)).permitAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated())
                .addFilterBefore(new TokenAuthenticationFilter(authentication, cookies), AnonymousAuthenticationFilter.class);
        if (cookies.enabled()) {
            http.csrf(c -> c.spa().requireCsrfProtectionMatcher(authenticatedByCookie(cookies)));
        } else {
            http.csrf(AbstractHttpConfigurer::disable);                    // jeton en en-tête : pas de CSRF possible
        }
        return http.build();
    }

    /** Auteur des écritures ({@code created_by}, {@code updated_by} d'AuditableEntity) : l'id du compte connecté. */
    @Bean
    AuditorAware<String> currentAccount() {
        return () -> Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .map(a -> a.getPrincipal() instanceof AuthenticatedAccount account ? account.id().toString() : null);
    }

    /** CSRF : seule une requête qui modifie et que le navigateur authentifie tout seul (cookie) est exposée. */
    private static RequestMatcher authenticatedByCookie(AuthCookies cookies) {
        return request -> !SAFE.contains(HttpMethod.valueOf(request.getMethod()))
                && request.getHeader(HttpHeaders.AUTHORIZATION) == null
                && (cookies.read(request, cookies.accessName()).isPresent() || cookies.read(request, cookies.refreshName()).isPresent());
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(Environment environment) {
        List<String> origins = Binder.get(environment).bind("app.auth.cors.allowed-origins", Bindable.listOf(String.class)).orElse(List.of());
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        if (origins.isEmpty()) return source;
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("*"));
        cors.setExposedHeaders(List.of(HttpHeaders.LOCATION, HttpHeaders.RETRY_AFTER, HttpHeaders.CONTENT_DISPOSITION));
        cors.setAllowCredentials(true);                                    // cookies
        source.registerCorsConfiguration("/**", cors);
        return source;
    }

    private static void unauthenticated(HttpServletRequest request, HttpServletResponse response, JsonMapper json) throws IOException {
        Object error = request.getAttribute(TokenAuthenticationFilter.ERROR);
        if (error instanceof ForbiddenException forbidden) {
            problem(request, response, json, HttpStatus.FORBIDDEN, forbidden.getMessage());
            return;
        }
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, error == null ? "Bearer" : "Bearer error=\"invalid_token\"");
        problem(request, response, json, HttpStatus.UNAUTHORIZED,
                error == null ? "authentication required" : ((Exception) error).getMessage());
    }

    private static void problem(HttpServletRequest request, HttpServletResponse response, JsonMapper json, HttpStatus status,
                                String detail) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setInstance(java.net.URI.create(request.getRequestURI()));
        response.setStatus(status.value());
        response.setContentType(OpenApiEnricher.PROBLEM_JSON);
        json.writeValue(response.getOutputStream(), problem);
    }

    // ------------------------------------------------------------------------------------------------ doc d'API

    /** Schémas d'authentification ({@code bearer}, et {@code cookie} en mode cookie). */
    @Bean
    OpenApiCustomizer authenticationSchemesInApiDoc(AuthCookies cookies) {
        return openApi -> {
            openApi.getComponents().addSecuritySchemes(BEARER, new SecurityScheme().type(SecurityScheme.Type.HTTP)
                    .scheme("bearer").description("Jeton d'accès : `Authorization: Bearer <jeton>`."));
            if (cookies.enabled()) {
                openApi.getComponents().addSecuritySchemes(COOKIE, new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.COOKIE).name(cookies.accessName()).description("Jeton d'accès en cookie (navigateur)."));
            }
        };
    }

    /**
     * Par opération (avant le tri des réponses par {@link OpenApiEnricher}) : hors {@code public-paths}, le jeton
     * demandé et la réponse 401 ; avec {@code @PreAuthorize}, le droit requis et la réponse 403.
     */
    @Bean
    OperationCustomizer securityInApiDoc(AuthCookies cookies) {
        List<PathPattern> open = publicPaths.stream().map(PathPatternParser.defaultInstance::parse).toList();
        return (operation, handler) -> {
            String path = mappedPath(handler.getBeanType()) + mappedPath(handler.getMethod());
            if (open.stream().noneMatch(p -> p.matches(PathContainer.parsePath(path.isEmpty() ? "/" : path)))) {
                operation.addSecurityItem(new SecurityRequirement().addList(BEARER));
                if (cookies.enabled()) operation.addSecurityItem(new SecurityRequirement().addList(COOKIE));
                OpenApiEnricher.addProblem(operation, HttpStatus.UNAUTHORIZED, "Pas de jeton valide : absent, expiré ou révoqué.");
            }
            PreAuthorize rule = handler.getMethodAnnotation(PreAuthorize.class);
            if (rule != null) {
                String needed = rule.value().replaceAll(".*hasAuthority\\('([^']+)'\\).*", "$1");
                String text = "Droit requis : `" + needed + "`.";
                operation.setDescription(operation.getDescription() == null ? text : operation.getDescription() + "\n\n" + text);
                OpenApiEnricher.addProblem(operation, HttpStatus.FORBIDDEN, "Le compte n'a pas le droit `" + needed + "`.");
            }
            return operation;
        };
    }

    private static String mappedPath(java.lang.reflect.AnnotatedElement element) {
        RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(element, RequestMapping.class);
        return mapping == null || mapping.path().length == 0 ? "" : mapping.path()[0];
    }
}
