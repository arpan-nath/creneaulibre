package com.creneaulibre.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.env.MockEnvironment;

class SessionCookiesTest {

    @ParameterizedTest
    @CsvSource({
            "'',        false, true",
            "prod,      false, true",
            "prod,      true,  true",
            "dev,       false, false",
            "test,      false, false",
            "dev,       true,  true",
            "test,      true,  true"})
    void isSecureOutsideDevAndTestOrOnDemand(String profile, boolean forced, boolean expected) {
        MockEnvironment environment = new MockEnvironment();
        if (!profile.isEmpty()) {
            environment.setActiveProfiles(profile);
        }
        SessionCookies cookies = new SessionCookies(environment, forced);

        // Both cookies need the same attributes, otherwise browsers would keep the original one.
        assertThat(cookies.create("jeton").isSecure()).isEqualTo(expected);
        assertThat(cookies.clear().isSecure()).isEqualTo(expected);
        assertThat(cookies.create("jeton").toString().contains("Secure")).isEqualTo(expected);
    }
}
