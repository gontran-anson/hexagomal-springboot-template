package com.dev.api.common.controller;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.Set;

/**
 * Modification partielle ({@code PATCH}, <a href="https://www.rfc-editor.org/rfc/rfc7396">JSON Merge Patch</a>) :
 * les champs présents remplacent ceux de la requête complète, {@code null} efface, les absents restent.
 * Le résultat est validé comme un corps {@code @Valid} (400 + {@code errors}).
 */
public final class MergePatch {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    private MergePatch() {
    }

    /** {@code current} (la requête complète équivalente à l'état actuel) modifiée par {@code changes}. */
    @SuppressWarnings("unchecked")
    public static <T> T apply(T current, JsonNode changes) {
        if (!(changes instanceof ObjectNode patch)) throw badRequest("PATCH body must be a JSON object");
        ObjectNode merged = JSON.valueToTree(current);
        for (Map.Entry<String, JsonNode> change : patch.properties()) {
            if (!merged.has(change.getKey())) throw badRequest("Unknown field '" + change.getKey() + "'");
            merged.set(change.getKey(), change.getValue());
        }
        T result;
        try {
            result = (T) JSON.treeToValue(merged, current.getClass());
        } catch (JacksonException e) {
            throw badRequest("Invalid value: " + e.getOriginalMessage());
        }
        Set<ConstraintViolation<T>> violations = VALIDATOR.validate(result);
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
        return result;
    }

    private static ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
