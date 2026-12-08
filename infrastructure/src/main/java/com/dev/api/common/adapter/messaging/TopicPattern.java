package com.dev.api.common.adapter.messaging;

import java.util.Arrays;
import java.util.List;

/** Correspondance de sujets façon RabbitMQ : mots séparés par {@code .}, {@code *} = un mot, {@code #} = zéro ou plus. */
final class TopicPattern {

    private TopicPattern() {}

    static boolean matches(String pattern, String topic) {
        return matches(Arrays.asList(pattern.split("\\.")), Arrays.asList(topic.split("\\.")));
    }

    private static boolean matches(List<String> pattern, List<String> topic) {
        if (pattern.isEmpty()) return topic.isEmpty();
        String head = pattern.get(0);
        List<String> rest = pattern.subList(1, pattern.size());
        if (head.equals("#")) {
            for (int i = 0; i <= topic.size(); i++) if (matches(rest, topic.subList(i, topic.size()))) return true;
            return false;
        }
        return !topic.isEmpty() && (head.equals("*") || head.equals(topic.get(0))) && matches(rest, topic.subList(1, topic.size()));
    }
}
