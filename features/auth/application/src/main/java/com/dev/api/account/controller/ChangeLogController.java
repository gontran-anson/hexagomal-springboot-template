package com.dev.api.account.controller;

import com.dev.api.common.controller.PageResponse;
import com.dev.api.common.model.Change;
import com.dev.api.common.model.PageQuery;
import com.dev.api.common.port.api.ChangeLogServicePort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

/**
 * Le journal des modifications.
 *
 * Qui a changé quoi, et quand, pour les données journalisées (comptes, profils, et les entités marquées
 * {@code @Journaled}). Lecture seule ; du plus récent au plus ancien.
 */
@RestController
@RequestMapping("/changes")
public class ChangeLogController {

    private final ChangeLogServicePort changes;
    private final JsonMapper json;

    public ChangeLogController(ChangeLogServicePort changes, JsonMapper json) {
        this.changes = changes;
        this.json = json;
    }

    /**
     * Lister les changements d'une table, ou d'un enregistrement.
     *
     * @param entity   la table. Ex. {@code profiles}
     * @param entityId facultatif : l'identifiant d'un enregistrement. Ex. {@code editor}
     * @param page     numéro de page, à partir de 0. Ex. {@code 0}
     * @param size     taille de page, de 1 à 100. Ex. {@code 20}
     * @return la page demandée
     */
    @GetMapping
    @PreAuthorize("hasAuthority('audit:read')")
    public PageResponse<ChangeResponse> listChanges(@RequestParam String entity,
                                                    @RequestParam(required = false) String entityId,
                                                    @RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "20") int size) {
        return PageResponse.from(changes.list(entity, entityId, PageQuery.of(page, size)), this::response);
    }

    private ChangeResponse response(Change c) {
        return new ChangeResponse(c.id(), c.entity(), c.entityId(), c.action(),
                c.changes() == null ? null : json.readTree(c.changes()), c.changedBy(), c.changedAt());
    }

    /**
     * Un changement.
     *
     * @param id        identifiant. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
     * @param entity    la table. Ex. {@code profiles}
     * @param entityId  l'enregistrement. Ex. {@code editor}
     * @param action    {@code CREATE}, {@code UPDATE} ou {@code DELETE}. Ex. {@code UPDATE}
     * @param changes   les champs changés : {@code [avant, après]} pour une modification. Ex. <code>{"name": ["Rédacteur", "Rédaction"]}</code>
     * @param changedBy identifiant du compte auteur. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
     * @param changedAt date du changement. Ex. {@code 2026-01-31T10:00:00Z}
     */
    public record ChangeResponse(UUID id, String entity, String entityId, String action, JsonNode changes,
                                 String changedBy, Instant changedAt) {}
}
