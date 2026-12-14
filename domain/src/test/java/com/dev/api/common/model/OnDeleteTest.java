package com.dev.api.common.model;

import com.dev.api.common.exception.ConflictException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OnDeleteTest {

    private final UUID parent = UUID.randomUUID();

    @Test
    void cascade_deletes_every_child() {
        List<UUID> children = List.of(UUID.randomUUID(), UUID.randomUUID());
        List<UUID> deleted = new ArrayList<>();

        OnDelete.cascade("Post", id -> children, deleted::add).before().accept(parent);

        assertThat(deleted).containsExactlyElementsOf(children);
    }

    @Test
    void restrict_refuses_while_children_remain() {
        OnDelete rule = OnDelete.restrict("Post", "comments", id -> true);

        assertThatThrownBy(() -> rule.before().accept(parent)).isInstanceOf(ConflictException.class)
                .hasMessageContaining("comments");
        OnDelete.restrict("Post", "comments", id -> false).before().accept(parent);
    }
}
