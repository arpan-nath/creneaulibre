package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.Cookie;
import java.util.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;

/** OWNER and STAFF permissions (contract v1.5, sections 2 and 9 to 11). */
class RbacApiTest extends ApiTestSupport {

    private static final String CHECKOUT = "{\"plan\": \"SOLO\"}";
    private static final String ICS = "{\"serviceId\": %d, \"practitionerName\": \"Dr. Roy\", \"icsContent\": "
            + "\"BEGIN:VCALENDAR\\r\\nBEGIN:VEVENT\\r\\nDTSTART:20270116T140000Z\\r\\nDTEND:20270116T143000Z\\r\\n"
            + "END:VEVENT\\r\\nEND:VCALENDAR\"}";

    @Autowired
    private JdbcTemplate jdbc;

    @Value("${app.jwt.secret}")
    private String secret;

    private Session owner;
    private Session staff;

    @BeforeEach
    void registerClinic() throws Exception {
        owner = register("Clinique Rosemont", "admin@rosemont.ca");
        staff = addStaff(owner, "reception@rosemont.ca");
    }

    @Test
    void staffIsRefusedOnEveryOwnerRoute() throws Exception {
        String pending = invite(owner, "autre@rosemont.ca");
        long invitationId = jdbc.queryForObject(
                "SELECT id FROM staff_invitations WHERE token = ?", Long.class, pending);
        long staffId = userId("reception@rosemont.ca");

        assertRefusedOnOwnerRoutes(staff, owner, invitationId, staffId);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM staff_invitations WHERE id = ?", String.class, invitationId))
                .isEqualTo("PENDING");
    }

    @Test
    void theRoleAlsoAppliesToTheSessionCookie() throws Exception {
        mockMvc.perform(delete(owner.path("/staff/" + userId("admin@rosemont.ca")))
                .cookie(new Cookie("creneaulibre_session", staff.token()))).andExpect(error(403, "FORBIDDEN"));
        mockMvc.perform(get(owner.path("/staff")).cookie(new Cookie("creneaulibre_session", staff.token())))
                .andExpect(status().isOk());
    }

    @Test
    void ownerAndStaffShareTheDailyRoutes() throws Exception {
        for (Session session : new Session[] {owner, staff}) {
            for (String path : new String[] {
                    "/staff", "/billing", "/calendar", "/services", "/slots", "/waitlist"}) {
                getAs(session.token(), session.path(path)).andExpect(status().isOk());
            }
            postAs(session.token(), session.path("/calendar/import-ics"), ICS.formatted(session.serviceId()))
                    .andExpect(status().isOk());
            postAs(session.token(), session.path("/services"), "{\"name\": \"Suivi\", \"durationMinutes\": 20}")
                    .andExpect(status().isCreated());
            long slot = createdId(postAs(session.token(), session.path("/slots"),
                    slotBody(session.serviceId(), "2027-01-17T14:30:00Z", "2027-01-17T15:00:00Z")));
            long entry = createdId(postAs(session.token(), session.path("/waitlist"),
                    entryBody(session.serviceId(), "Marie")));
            getAs(session.token(), session.path("/slots/" + slot + "/cancel-preview")).andExpect(status().isOk());
            postAs(session.token(), session.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk());
            getAs(session.token(), session.path("/slots/" + slot + "/offers")).andExpect(status().isOk());
            postAs(session.token(), session.path("/waitlist/" + entry + "/cancel"), null).andExpect(status().isOk());
        }
    }

    @Test
    void ownerReachesTheOwnerRoutes() throws Exception {
        // Stripe is not configured in tests: 503 proves that the request went through the access control.
        postAs(owner.token(), owner.path("/billing/checkout"), CHECKOUT)
                .andExpect(error(503, "BILLING_NOT_CONFIGURED"));
        postAs(owner.token(), owner.path("/billing/portal"), null).andExpect(error(503, "BILLING_NOT_CONFIGURED"));
        postAs(owner.token(), owner.path("/calendar/rotate-token"), null).andExpect(status().isOk());
        send(delete(owner.path("/staff/" + userId("reception@rosemont.ca"))), owner.token(), null)
                .andExpect(status().isNoContent());
    }

    @Test
    void nobodyReachesAnotherClinic() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        long otherOwner = userId("admin@laurier.ca");

        for (Session session : new Session[] {owner, staff}) {
            for (String path : new String[] {
                    "/staff", "/billing", "/calendar", "/services", "/slots", "/waitlist"}) {
                getAs(session.token(), other.path(path)).andExpect(error(403, "FORBIDDEN"));
            }
            postAs(session.token(), other.path("/calendar/import-ics"), ICS.formatted(other.serviceId()))
                    .andExpect(error(403, "FORBIDDEN"));
            assertRefusedOnOwnerRoutes(session, other, 1, otherOwner);
        }
    }

    @Test
    void theRoleIsReturnedByLoginAndMe() throws Exception {
        postAs(null, "/api/auth/login",
                "{\"email\": \"reception@rosemont.ca\", \"password\": \"" + PASSWORD + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("STAFF"));
        getAs(staff.token(), "/api/auth/me").andExpect(status().isOk()).andExpect(jsonPath("$.role").value("STAFF"));
        assertThat(SignedJWT.parse(staff.token()).getJWTClaimsSet().getStringClaim("role")).isEqualTo("STAFF");
        assertThat(SignedJWT.parse(owner.token()).getJWTClaimsSet().getStringClaim("role")).isEqualTo("OWNER");
    }

    /** Tokens issued before v1.5 stay valid for a few hours, with the role stored in the database. */
    @Test
    void aTokenWithoutRoleGetsTheRoleOfTheDatabase() throws Exception {
        String ownerToken = tokenWithoutRole("admin@rosemont.ca");
        String staffToken = tokenWithoutRole("reception@rosemont.ca");
        invite(owner, "autre@rosemont.ca");

        getAs(ownerToken, owner.path("/slots")).andExpect(status().isOk());
        getAs(ownerToken, owner.path("/staff")).andExpect(status().isOk())
                .andExpect(jsonPath("$.invitations.length()").value(2));
        postAs(ownerToken, owner.path("/calendar/rotate-token"), null).andExpect(status().isOk());

        getAs(staffToken, owner.path("/slots")).andExpect(status().isOk());
        getAs(staffToken, owner.path("/staff")).andExpect(status().isOk())
                .andExpect(jsonPath("$.invitations").isEmpty());
        postAs(staffToken, owner.path("/calendar/rotate-token"), null).andExpect(error(403, "FORBIDDEN"));
    }

    @Test
    void aRoleChangeAppliesToTheTokensAlreadyIssued() throws Exception {
        jdbc.update("UPDATE users SET role = 'STAFF' WHERE email = 'admin@rosemont.ca'");
        jdbc.update("UPDATE users SET role = 'OWNER' WHERE email = 'reception@rosemont.ca'");

        getAs(owner.token(), owner.path("/staff")).andExpect(status().isOk())
                .andExpect(jsonPath("$.invitations").isEmpty());
        postAs(owner.token(), owner.path("/calendar/rotate-token"), null).andExpect(error(403, "FORBIDDEN"));

        getAs(staff.token(), staff.path("/staff")).andExpect(status().isOk())
                .andExpect(jsonPath("$.invitations.length()").value(1));
        postAs(staff.token(), staff.path("/calendar/rotate-token"), null).andExpect(status().isOk());
    }

    @Test
    void removingAStaffMemberRevokesTheirTokenImmediately() throws Exception {
        String[] paths = {staff.path("/waitlist"), staff.path("/calendar"), "/api/auth/me"};
        Cookie cookie = new Cookie("creneaulibre_session", staff.token());
        long slot = createdId(postAs(owner.token(), owner.path("/slots"),
                slotBody(owner.serviceId(), "2027-01-17T14:30:00Z", "2027-01-17T15:00:00Z")));
        for (String path : paths) {
            getAs(staff.token(), path).andExpect(status().isOk());
            mockMvc.perform(get(path).cookie(cookie)).andExpect(status().isOk());
        }

        send(delete(owner.path("/staff/" + userId("reception@rosemont.ca"))), owner.token(), null)
                .andExpect(status().isNoContent());

        for (String path : paths) {
            getAs(staff.token(), path).andExpect(error(401, "UNAUTHORIZED"));
            mockMvc.perform(get(path).cookie(cookie)).andExpect(error(401, "UNAUTHORIZED"));
        }
        postAs(staff.token(), staff.path("/slots/" + slot + "/cancel"), null).andExpect(error(401, "UNAUTHORIZED"));
        assertThat(jdbc.queryForObject("SELECT status FROM slots WHERE id = ?", String.class, slot))
                .isEqualTo("BOOKED");

        // Public routes still ignore the token, and the rest of the team is unaffected.
        getAs(staff.token(), "/api/health").andExpect(status().isOk());
        postAs(staff.token(), "/api/auth/logout", null).andExpect(status().isNoContent());
        getAs(owner.token(), owner.path("/waitlist")).andExpect(status().isOk());
    }

    private String tokenWithoutRole(String email) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
                .subject(Long.toString(userId(email)))
                .claim("clinicId", owner.clinicId())
                .expirationTime(Date.from(NOW.plusSeconds(60)))
                .build());
        jwt.sign(new MACSigner(secret));
        return jwt.serialize();
    }

    private void assertRefusedOnOwnerRoutes(Session caller, Session target, long invitationId, long userId)
            throws Exception {
        postAs(caller.token(), target.path("/billing/checkout"), CHECKOUT).andExpect(error(403, "FORBIDDEN"));
        postAs(caller.token(), target.path("/billing/portal"), null).andExpect(error(403, "FORBIDDEN"));
        postAs(caller.token(), target.path("/calendar/rotate-token"), null).andExpect(error(403, "FORBIDDEN"));
        send(patch(target.path("/contact")), caller.token(), "{\"phone\": \"514-555-0123\"}")
                .andExpect(error(403, "FORBIDDEN"));
        postAs(caller.token(), target.path("/staff/invitations"), emailBody("x@rosemont.ca"))
                .andExpect(error(403, "FORBIDDEN"));
        send(delete(target.path("/staff/invitations/" + invitationId)), caller.token(), null)
                .andExpect(error(403, "FORBIDDEN"));
        send(delete(target.path("/staff/" + userId)), caller.token(), null).andExpect(error(403, "FORBIDDEN"));
    }

    private long userId(String email) {
        return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
    }
}
