package com.creneaulibre.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class CorsConfigTest {

    @Test
    void acceptsExplicitOriginsWithCredentials() {
        var cors = SecurityConfig.corsConfiguration(List.of("https://a.example", "https://b.example"));

        assertThat(cors.getAllowCredentials()).isTrue();
        assertThat(cors.getAllowedOrigins()).containsExactly("https://a.example", "https://b.example");
        assertThat(cors.getAllowedMethods())
                .containsExactlyInAnyOrder("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
        assertThat(cors.getAllowedHeaders())
                .containsExactlyInAnyOrder("Authorization", "Content-Type", "Accept", "X-Admin-Token");
    }

    @Test
    void refusesAWildcardOrigin() {
        for (List<String> origins : List.of(List.of("*"), List.of("https://a.example", " * "),
                List.of("https://*.example"))) {
            assertThatThrownBy(() -> SecurityConfig.corsConfiguration(origins))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("CORS_ALLOWED_ORIGINS");
        }
    }
}
