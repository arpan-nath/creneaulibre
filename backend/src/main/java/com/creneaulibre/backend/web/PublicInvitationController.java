package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.AcceptInvitationRequest;
import com.creneaulibre.backend.dto.AuthResponse;
import com.creneaulibre.backend.dto.PublicInvitationResponse;
import com.creneaulibre.backend.security.SessionCookies;
import com.creneaulibre.backend.service.PublicInvitationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Unauthenticated: the token of the link sent by the owner is the secret. */
@RestController
@RequestMapping("/api/public/invitations/{token}")
public class PublicInvitationController {

    private final PublicInvitationService invitations;
    private final SessionCookies cookies;

    public PublicInvitationController(PublicInvitationService invitations, SessionCookies cookies) {
        this.invitations = invitations;
        this.cookies = cookies;
    }

    @GetMapping
    public PublicInvitationResponse get(@PathVariable String token) {
        return invitations.get(token);
    }

    /** Opens the session of the new member, like a registration. */
    @PostMapping("/accept")
    public ResponseEntity<AuthResponse> accept(
            @PathVariable String token, @Valid @RequestBody AcceptInvitationRequest request) {
        AuthResponse response = invitations.accept(token, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.SET_COOKIE, cookies.create(response.token()).toString())
                .body(response);
    }
}
