package com.creneaulibre.backend.security;

import com.creneaulibre.backend.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.stereotype.Component;

/**
 * Recognizes the administrators, by the X-Admin-Token header or by the session of a user listed in ADMIN_EMAILS. An
 * invalid credential is the same as none: it is never reported.
 */
@Component
class AdminAuthorizer {

    static final String TOKEN_HEADER = "X-Admin-Token";

    private final AdminProperties admin;
    private final JwtDecoder jwtDecoder;
    private final UserRepository users;
    private final BearerTokenResolver sessionToken = new HeaderOrCookieTokenResolver();

    AdminAuthorizer(AdminProperties admin, JwtDecoder jwtDecoder, UserRepository users) {
        this.admin = admin;
        this.jwtDecoder = jwtDecoder;
        this.users = users;
    }

    boolean isAdmin(HttpServletRequest request) {
        return admin.matchesToken(request.getHeader(TOKEN_HEADER)) || hasAdminSession(request);
    }

    /** Same checks as on the protected routes, then the current email of the user, from the database. */
    private boolean hasAdminSession(HttpServletRequest request) {
        try {
            String token = sessionToken.resolve(request);
            if (token == null) {
                return false;
            }
            Jwt jwt = jwtDecoder.decode(token);
            return users.findEmailByIdAndClinicId(
                            CurrentUserJwtConverter.userId(jwt), CurrentUserJwtConverter.clinicId(jwt))
                    .filter(admin::isAdminEmail)
                    .isPresent();
        } catch (JwtException | AuthenticationException e) {
            return false;
        }
    }
}
