package com.creneaulibre.backend.security;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/** The HttpOnly cookie that carries the JWT of the dashboard. */
@Component
public class SessionCookies {

    public static final String NAME = "creneaulibre_session";
    /** Set by the contract. The JWT inside may expire sooner (JWT_EXPIRATION): the API then answers 401. */
    private static final Duration MAX_AGE = Duration.ofDays(1);

    private final boolean secure;

    /** @param forceSecure APP_COOKIE_SECURE; without it, only the dev and test profiles allow plain HTTP */
    public SessionCookies(Environment environment, @Value("${app.cookie.secure}") boolean forceSecure) {
        this.secure = forceSecure || !environment.acceptsProfiles(Profiles.of("dev", "test"));
    }

    public ResponseCookie create(String jwt) {
        return cookie(jwt, MAX_AGE);
    }

    /** Same attributes as {@link #create}: otherwise browsers would keep the original cookie. */
    public ResponseCookie clear() {
        return cookie("", Duration.ZERO);
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(NAME, value)
                .path("/api")
                .httpOnly(true)
                .sameSite("Lax")
                .secure(secure)
                .maxAge(maxAge)
                .build();
    }
}
