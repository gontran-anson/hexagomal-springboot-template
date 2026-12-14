package com.dev.api.common.controller;

import com.dev.api.common.model.PageQuery.Order;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** L'ordre demandé par {@code ?sort=-createdAt,title} ({@code -} : décroissant). Un champ inconnu → 400. */
public final class Sorting {

    private Sorting() {
    }

    /** {@code null} ou vide → aucun ordre (du plus ancien au plus récent). */
    public static List<Order> parse(String text, Set<String> sortable) {
        if (text == null || text.isBlank()) return List.of();
        List<Order> orders = new ArrayList<>();
        for (String part : text.split(",")) {
            String name = part.trim();
            boolean descending = name.startsWith("-");
            if (descending) name = name.substring(1);
            if (!sortable.contains(name)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "unknown sort '" + name + "' (available: " + String.join(", ", new java.util.TreeSet<>(sortable)) + ")");
            }
            orders.add(new Order(name, descending));
        }
        return orders;
    }
}
