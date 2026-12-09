package com.dev.api.account.controller;

import com.dev.api.account.port.api.AccessServicePort;
import com.dev.api.common.controller.PageResponse;
import com.dev.api.common.model.PageQuery;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Les rôles.
 *
 * Droits élémentaires ({@code ressource:action}), fixés par les migrations : chaque module verrouillé par rôle
 * ajoute les siens. À donner par les profils ou compte par compte.
 */
@RestController
@RequestMapping("/roles")
public class RoleController {

    private final AccessServicePort access;

    public RoleController(AccessServicePort access) {
        this.access = access;
    }

    /**
     * Lister les rôles, page par page.
     *
     * @param page numéro de page, à partir de 0. Ex. {@code 0}
     * @param size taille de page, de 1 à 100. Ex. {@code 100}
     * @return la page demandée
     */
    @GetMapping
    @PreAuthorize("hasAuthority('access:read')")
    public PageResponse<RoleResponse> listRoles(@RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "100") int size) {
        return PageResponse.from(access.listRoles(PageQuery.of(page, size)), RoleResponse::from);
    }
}
