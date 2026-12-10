package com.sihwan.market.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class JwtSecretTest {

    private final SecurityConfig config = new SecurityConfig();

    @Test
    void short_secret_is_rejected_at_startup() {
        assertThatThrownBy(() -> config.jwtSecretKey("abc")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void secret_of_32_bytes_is_accepted() {
        assertThat(config.jwtSecretKey("0123456789abcdef0123456789abcdef")).isNotNull();
    }
}
