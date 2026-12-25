package com.creneaulibre.backend.security;

import com.creneaulibre.backend.domain.UserRole;
import java.time.Clock;
import java.time.Instant;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

@Service
public class TokenService {

    /** Clinique de l'utilisateur, comparée au {clinicId} de l'URL par {@link SecurityConfig}. */
    static final String CLINIC_ID_CLAIM = "clinicId";

    /** Role of the user, "OWNER" or "STAFF"; absent from the tokens issued before v1.5. */
    static final String ROLE_CLAIM = "role";

    private final JwtEncoder encoder;
    private final JwtProperties properties;
    private final Clock clock;

    public TokenService(JwtEncoder encoder, JwtProperties properties, Clock clock) {
        this.encoder = encoder;
        this.properties = properties;
        this.clock = clock;
    }

    /** A token without role is not trusted as that of an owner: logging in again is enough to get a new one. */
    public static boolean isOwner(Jwt jwt) {
        return UserRole.OWNER.name().equals(jwt.getClaim(ROLE_CLAIM));
    }

    public String issue(Long userId, Long clinicId, UserRole role) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(userId.toString())
                .claim(CLINIC_ID_CLAIM, clinicId)
                .claim(ROLE_CLAIM, role.name())
                .issuedAt(now)
                .expiresAt(now.plus(properties.expiration()))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
