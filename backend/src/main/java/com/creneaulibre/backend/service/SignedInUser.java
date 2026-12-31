package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.repository.UserRepository;
import java.util.Optional;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/** Author of the current request. */
@Component
class SignedInUser {

    private final UserRepository users;

    SignedInUser(UserRepository users) {
        this.users = users;
    }

    /** Read from the database: the claims of the token may be outdated. Empty outside an authenticated request. */
    Optional<User> find() {
        return SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken jwt
                ? users.findById(Long.valueOf(jwt.getToken().getSubject()))
                : Optional.empty();
    }
}
