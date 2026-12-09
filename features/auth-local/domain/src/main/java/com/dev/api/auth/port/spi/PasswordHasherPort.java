package com.dev.api.auth.port.spi;

/** Hachage lent et salé des mots de passe (BCrypt). */
public interface PasswordHasherPort {

    String hash(String password);

    boolean matches(String password, String hash);
}
