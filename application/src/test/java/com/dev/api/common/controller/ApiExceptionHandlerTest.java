package com.dev.api.common.controller;

import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.ConflictException;
import com.dev.api.common.exception.NotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Test d'adaptateur entrant : MockMvc autonome (sans démarrer Spring Boot) sur un contrôleur de test
 * qui lève chaque type d'erreur. Vérifie le contrat d'erreur de toute l'API.
 */
class ApiExceptionHandlerTest {

    @RestController
    static class Failing {
        record Body(@NotBlank String name, @Positive int age) {}

        @GetMapping("/not-found") void notFound() { throw new NotFoundException("User", 42); }
        @GetMapping("/conflict") void conflict() { throw new ConflictException("email already used"); }
        @GetMapping("/rule") void rule() { throw new BusinessRuleException("too late to cancel"); }
        @GetMapping("/boom") void boom() { throw new IllegalStateException("password=secret leaked in message"); }
        @PostMapping("/validate") void validate(@Valid @RequestBody Body body) {}
    }

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Failing())
            .setControllerAdvice(new ApiExceptionHandler())
            .build();

    @Test
    void not_found_is_404_problem_detail() throws Exception {
        mvc.perform(get("/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("User 42 not found"));
    }

    @Test
    void conflict_is_409() throws Exception {
        mvc.perform(get("/conflict")).andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("email already used"));
    }

    @Test
    void business_rule_is_422() throws Exception {
        mvc.perform(get("/rule")).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value("too late to cancel"));
    }

    @Test
    void unexpected_error_is_500_without_leaking_the_message() throws Exception {
        mvc.perform(get("/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("Unexpected error"));
    }

    @Test
    void invalid_body_is_400_with_one_error_per_field() throws Exception {
        mvc.perform(post("/validate").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\",\"age\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.age").exists());
    }

    @Test
    void unreadable_json_is_400() throws Exception {
        mvc.perform(post("/validate").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest());
    }
}
