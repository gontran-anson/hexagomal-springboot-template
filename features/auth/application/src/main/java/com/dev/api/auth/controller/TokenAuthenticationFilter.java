package com.dev.api.auth.controller;

import com.dev.api.auth.model.AuthenticatedAccount;
import com.dev.api.auth.port.api.AuthenticationServicePort;
import com.dev.api.common.exception.DomainException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Lit le jeton ({@code Authorization: Bearer …}, sinon le cookie d'accès) et le fait vérifier par le domaine.
 * Valide : la requête est celle de ce compte, ses rôles deviennent ses autorités ({@code hasAuthority('post:read')}).
 * Invalide : la requête reste anonyme et l'erreur est gardée pour la réponse 401/403 ({@link #ERROR}).
 * Pas un {@code @Component} : Spring Boot l'enregistrerait aussi hors de la chaîne de sécurité.
 */
public final class TokenAuthenticationFilter extends OncePerRequestFilter {

    /** Attribut de requête : l'exception du jeton refusé. */
    public static final String ERROR = TokenAuthenticationFilter.class.getName() + ".error";
    private static final String BEARER = "Bearer ";

    private final AuthenticationServicePort authentication;
    private final AuthCookies cookies;

    public TokenAuthenticationFilter(AuthenticationServicePort authentication, AuthCookies cookies) {
        this.authentication = authentication;
        this.cookies = cookies;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = token(request);
        if (token != null) {
            try {
                AuthenticatedAccount account = authentication.authenticate(token);
                var authorities = account.roles().stream().map(SimpleGrantedAuthority::new).toList();
                SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(account, null, authorities));
            } catch (DomainException e) {
                request.setAttribute(ERROR, e);
            }
        }
        chain.doFilter(request, response);
    }

    private String token(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            return header.substring(BEARER.length()).trim();
        }
        return cookies.read(request, cookies.accessName()).orElse(null);
    }
}
