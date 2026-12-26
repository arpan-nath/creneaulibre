package com.creneaulibre.backend.security;

import com.creneaulibre.backend.domain.UserRole;
import java.time.Clock;
import java.time.Instant;
import org.springframework.security.core.Authentication;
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

    /** Role of the user, "OWNER" or "STAFF". Informative only: {@link CurrentUserJwtConverter} reads the role in the database. */
    static final String ROLE_CLAIM = "role";

    private final JwtEncoder encoder;
    private final JwtProperties properties;
    private final Clock clock;

    public TokenService(JwtEncoder encoder, JwtProperties properties, Clock clock) {
        this.encoder = encoder;
        this.properties = properties;
        this.clock = clock;
    }

    /** Based on the authority set by {@link CurrentUserJwtConverter} from the database, never on the role claim. */
    public static boolean isOwner(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(granted -> authority(UserRole.OWNER).equals(granted.getAuthority()));
    }

    static String authority(UserRole role) {
        return "ROLE_" + role.name();
    }

    /** Clinic of a verified token, whose claims were checked by {@link CurrentUserJwtConverter}. */
    public static Long clinicId(Jwt jwt) {
        return jwt.getClaim(CLINIC_ID_CLAIM);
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
