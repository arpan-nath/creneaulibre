package com.creneaulibre.backend.security;

import com.creneaulibre.backend.domain.UserRole;
import com.creneaulibre.backend.repository.UserRepository;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Checks at each request that the user of a verified JWT still belongs to the clinic of that JWT, so that removing a
 * user revokes their tokens at once. The only authority is the current role from the database: the role claim is
 * ignored, whether it is outdated or absent (tokens issued before v1.5).
 */
@Component
class CurrentUserJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final UserRepository users;

    CurrentUserJwtConverter(UserRepository users) {
        this.users = users;
    }

    /** @throws BadCredentialsException if the claims are invalid or the user is gone; answered with a 401 */
    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        UserRole role = users.findRoleByIdAndClinicId(userId(jwt), clinicId(jwt))
                .orElseThrow(() -> new BadCredentialsException("The user of the token no longer exists"));
        return new JwtAuthenticationToken(
                jwt, AuthorityUtils.createAuthorityList(TokenService.authority(role)));
    }

    /** @throws BadCredentialsException if the claim is missing or malformed */
    static Long userId(Jwt jwt) {
        try {
            return Long.valueOf(jwt.getSubject());
        } catch (NumberFormatException e) {
            // Also thrown when the subject is missing.
            throw new BadCredentialsException("Missing or malformed subject", e);
        }
    }

    /** @throws BadCredentialsException if the claim is missing or malformed */
    static Long clinicId(Jwt jwt) {
        // Integers are always decoded as Long; anything else (text, decimal, too large) is malformed.
        if (jwt.getClaim(TokenService.CLINIC_ID_CLAIM) instanceof Long clinicId) {
            return clinicId;
        }
        throw new BadCredentialsException("Missing or malformed clinicId");
    }
}
