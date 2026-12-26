package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.AuthResponse;
import com.creneaulibre.backend.dto.LoginRequest;
import com.creneaulibre.backend.dto.MeResponse;
import com.creneaulibre.backend.dto.RegisterRequest;
import com.creneaulibre.backend.security.SessionCookies;
import com.creneaulibre.backend.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The JWT is returned both in the body, for API clients, and in an HttpOnly cookie, for browsers. */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;
    private final SessionCookies cookies;

    public AuthController(AuthService auth, SessionCookies cookies) {
        this.auth = auth;
        this.cookies = cookies;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return withSession(HttpStatus.CREATED, auth.register(request));
    }

    /** Opens a session in a new demo clinic. Any body is ignored. */
    @PostMapping("/demo")
    public ResponseEntity<AuthResponse> demo() {
        return withSession(HttpStatus.CREATED, auth.demo());
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return withSession(HttpStatus.OK, auth.login(request));
    }

    @GetMapping("/me")
    public MeResponse me(@AuthenticationPrincipal Jwt jwt) {
        return auth.me(Long.valueOf(jwt.getSubject()));
    }

    /** Public, so that a browser can always get rid of an expired cookie. The JWT itself is not revoked. */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout() {
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.clear().toString()).build();
    }

    private ResponseEntity<AuthResponse> withSession(HttpStatus status, AuthResponse response) {
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, cookies.create(response.token()).toString())
                .body(response);
    }
}
