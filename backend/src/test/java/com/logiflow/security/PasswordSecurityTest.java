package com.logiflow.security;

import com.logiflow.config.PasswordConfig;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordSecurityTest {

    private final PasswordEncoder passwordEncoder = new PasswordConfig().passwordEncoder();

    @Test
    void usesBCryptAndHashesPasswordsWithUniqueSalt() {
        assertThat(passwordEncoder).isInstanceOf(BCryptPasswordEncoder.class);

        String rawPassword = "Strong!Partner#Password123";
        String firstHash = passwordEncoder.encode(rawPassword);
        String secondHash = passwordEncoder.encode(rawPassword);

        assertThat(firstHash).isNotEqualTo(rawPassword);
        assertThat(firstHash).startsWith("$2");
        assertThat(firstHash).isNotEqualTo(secondHash);

        assertThat(passwordEncoder.matches(rawPassword, firstHash)).isTrue();
        assertThat(passwordEncoder.matches(rawPassword, secondHash)).isTrue();
        assertThat(passwordEncoder.matches("WrongPassword123", firstHash)).isFalse();
    }
}
