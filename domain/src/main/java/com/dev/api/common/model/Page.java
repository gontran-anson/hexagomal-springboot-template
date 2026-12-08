package com.dev.api.common.model;

import java.util.List;
import java.util.function.Function;

/** Une page de résultats. Indépendante de Spring Data : le domaine ne connaît pas {@code org.springframework.data.domain.Page}. */
public record Page<T>(List<T> items, int page, int size, long totalElements) {

    public Page {
        items = List.copyOf(items);
    }

    public int totalPages() {
        return (int) ((totalElements + size - 1) / size);
    }

    public <R> Page<R> map(Function<T, R> mapper) {
        return new Page<>(items.stream().map(mapper).toList(), page, size, totalElements);
    }
}
