package com.dev.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Point d'entrée. Placée dans le package racine {@code com.dev.api} pour que le scan Spring
 * trouve les contrôleurs ({@code application}) et les adaptateurs ({@code infrastructure}).
 * Les cas d'usage du domaine, eux, ne sont pas annotés : ils sont déclarés dans les {@code *Configuration}.
 */
@SpringBootApplication
public class ApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiApplication.class, args);
    }
}
