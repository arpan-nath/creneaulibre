package com.creneaulibre.backend.security;

import com.creneaulibre.backend.domain.UserRole;
import com.creneaulibre.backend.repository.UserRepository;
import com.creneaulibre.backend.repository.UserRepository.Account;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.stereotype.Component;

/**
 * Recognizes the administrators, by the X-Admin-Token header or by the session of a user listed in ADMIN_EMAILS, who
 * must also be the OWNER of a clinic that is not a demo. When the header is present, even blank, it alone decides and
 * the session is ignored.
 */
@Component
class AdminAuthorizer {

    enum Decision {
        ALLOW,
        /** Neither the header nor a valid session. */
        UNAUTHORIZED,
        /** Wrong header, or valid session of an ordinary user: the route must look like an unknown one. */
        NOT_FOUND
    }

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

    Decision decide(HttpServletRequest request) {
        String token = request.getHeader(TOKEN_HEADER);
        if (token != null) {
            return allowIf(admin.matchesToken(token));
        }
        return sessionAccount(request)
                .map(account -> allowIf(isAdmin(account)))
                .orElse(Decision.UNAUTHORIZED);
    }

    private boolean isAdmin(Account account) {
        return account.role() == UserRole.OWNER && !account.demo() && admin.isAdminEmail(account.email());
    }

    private static Decision allowIf(boolean isAdmin) {
        return isAdmin ? Decision.ALLOW : Decision.NOT_FOUND;
    }

    /**
     * Current account of the user of the session, from the database, or empty without a valid session. Same checks as
     * on the protected routes.
     */
    private Optional<Account> sessionAccount(HttpServletRequest request) {
        try {
            String token = sessionToken.resolve(request);
            if (token == null) {
                return Optional.empty();
            }
            Jwt jwt = jwtDecoder.decode(token);
            return users.findAccountByIdAndClinicId(
                    CurrentUserJwtConverter.userId(jwt), CurrentUserJwtConverter.clinicId(jwt));
        } catch (JwtException | AuthenticationException e) {
            return Optional.empty();
        }
    }
}
