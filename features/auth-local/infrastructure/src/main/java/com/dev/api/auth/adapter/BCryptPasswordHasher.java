package com.dev.api.auth.adapter;

import com.dev.api.auth.port.spi.PasswordHasherPort;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** BCrypt ; {@code strength} = log2 du nombre de tours (12 ≈ 250 ms : lent exprès, contre la force brute). */
public final class BCryptPasswordHasher implements PasswordHasherPort {

    private final BCryptPasswordEncoder bcrypt;

    public BCryptPasswordHasher(int strength) {
        this.bcrypt = new BCryptPasswordEncoder(strength);
    }

    @Override
    public String hash(String password) {
        return bcrypt.encode(password);
    }

    @Override
    public boolean matches(String password, String hash) {
        return password != null && bcrypt.matches(password, hash);
    }
}
