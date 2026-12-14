package com.dev.api.common.controller;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IncludesTest {

    record Post(UUID id, UUID authorId) {}

    record PostView(UUID id, Object author, Object comments) {}

    /** Relation factice : compte ses chargements, renvoie le nom des sous-relations demandées. */
    static class Fake implements Relation<Post> {
        final String name;
        final boolean preloaded;
        final List<Integer> batches = new ArrayList<>();

        Fake(String name, boolean preloaded) {
            this.name = name;
            this.preloaded = preloaded;
        }

        public String name() {
            return name;
        }

        public boolean preloaded() {
            return preloaded;
        }

        public Map<UUID, ?> load(List<Post> models, Include nested) {
            batches.add(models.size());
            return Includes.perModel(models, Post::id, p -> name + nested.names());
        }
    }

    private final List<Post> posts = List.of(new Post(UUID.randomUUID(), UUID.randomUUID()), new Post(UUID.randomUUID(), null));

    private List<PostView> render(String include, Fake... relations) {
        return Includes.render("Post", posts, Include.parse(include), List.of(relations), Post::id,
                (p, rel) -> new PostView(p.id(), rel.apply("author"), rel.apply("comments")));
    }

    @Test
    void loads_each_requested_relation_once_for_the_whole_list() {
        Fake author = new Fake("author", false);
        Fake comments = new Fake("comments", false);

        List<PostView> views = render("comments.author", author, comments);

        assertThat(comments.batches).containsExactly(2);
        assertThat(author.batches).isEmpty();
        assertThat(views).allSatisfy(v -> {
            assertThat(v.comments()).isEqualTo("comments[author]");
            assertThat(v.author()).isNull();
        });
    }

    @Test
    void preloaded_relations_come_without_being_asked() {
        Fake author = new Fake("author", true);

        assertThat(render(null, author)).allSatisfy(v -> assertThat(v.author()).isEqualTo("author[]"));
    }

    @Test
    void unknown_or_too_deep_includes_are_400() {
        assertThatThrownBy(() -> render("tags", new Fake("author", false)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("available: author");
        assertThatThrownBy(() -> Include.parse("a.b.c.d")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> Include.parse("a;drop")).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void defaults_stop_after_the_maximum_depth() {
        Include deepest = Include.parse("a.b.c").get("a").get("b").get("c");

        assertThat(deepest.withDefaults(List.of("x")).exhausted()).isTrue();
        assertThat(Include.NONE.withDefaults(List.of("x")).names()).containsExactly("x");
    }
}
