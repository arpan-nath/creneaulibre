package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

/** Team management by the owner (contract v1.5, section 10). */
class StaffApiTest extends ApiTestSupport {

    private static final String EMAIL = "reception@rosemont.ca";

    @Autowired
    private JdbcTemplate jdbc;

    private Session owner;

    @BeforeEach
    void registerClinic() throws Exception {
        owner = register("Clinique Rosemont", "admin@rosemont.ca");
    }

    @Test
    void invitesForSevenDays() throws Exception {
        postAs(owner.token(), owner.path("/staff/invitations"), emailBody("  Reception@Rosemont.CA "))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.role").value("STAFF"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.inviteUrl", matchesPattern("http://localhost:3000/invite/[0-9a-f]{64}")))
                .andExpect(jsonPath("$.expiresAt").value("2027-01-22T12:00:00Z"))
                .andExpect(jsonPath("$.createdAt").value("2027-01-15T12:00:00Z"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"email\": \"  \"}", "{\"email\": \"pas-un-courriel\"}", "{\"email\": \"a@b\"}"})
    void refusesAnInvalidEmail(String body) throws Exception {
        postAs(owner.token(), owner.path("/staff/invitations"), body).andExpect(error(400, "VALIDATION_ERROR"));
    }

    @Test
    void refusesTheEmailOfAnyExistingUser() throws Exception {
        register("Clinique Laurier", "admin@laurier.ca");

        inviteAgain("ADMIN@rosemont.ca").andExpect(error(409, "EMAIL_ALREADY_EXISTS"));
        inviteAgain("admin@laurier.ca").andExpect(error(409, "EMAIL_ALREADY_EXISTS"));
    }

    @Test
    void refusesASecondActiveInvitationOfTheSameClinicOnly() throws Exception {
        invite(owner, EMAIL);

        inviteAgain("RECEPTION@rosemont.ca").andExpect(error(409, "INVITATION_ALREADY_PENDING"));
        invite(register("Clinique Laurier", "admin@laurier.ca"), EMAIL);
    }

    @Test
    void anExpiredOrRevokedInvitationCanBeReplaced() throws Exception {
        invite(owner, EMAIL);
        // Boundary: an invitation is no longer valid at the very instant of its expiration.
        jdbc.update("UPDATE staff_invitations SET expires_at = '2027-01-15 12:00:00'");
        invite(owner, EMAIL);
        revoke(owner, latestInvitation()).andExpect(status().isNoContent());
        invite(owner, EMAIL);

        getAs(owner.token(), owner.path("/staff"))
                .andExpect(jsonPath("$.invitations[*].status", contains("PENDING", "REVOKED", "EXPIRED")));
    }

    @Test
    void listsTheTeamAndHidesInvitationsFromStaff() throws Exception {
        Session staff = addStaff(owner, EMAIL);
        String pending = invite(owner, "autre@rosemont.ca");
        addStaff(register("Clinique Laurier", "admin@laurier.ca"), "reception@laurier.ca");

        getAs(owner.token(), owner.path("/staff"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.members[0].length()").value(4))
                .andExpect(jsonPath("$.members[0].id").isNumber())
                .andExpect(jsonPath("$.members[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.members[*].email", contains("admin@rosemont.ca", EMAIL)))
                .andExpect(jsonPath("$.members[*].role", contains("OWNER", "STAFF")))
                .andExpect(jsonPath("$.invitations[*].email", contains("autre@rosemont.ca", EMAIL)))
                .andExpect(jsonPath("$.invitations[*].status", contains("PENDING", "ACCEPTED")))
                .andExpect(jsonPath("$.invitations[0].inviteUrl").value("http://localhost:3000/invite/" + pending));

        getAs(staff.token(), staff.path("/staff"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members.length()").value(2))
                .andExpect(jsonPath("$.invitations").isArray())
                .andExpect(jsonPath("$.invitations").isEmpty());
    }

    @Test
    void revokesAPendingInvitation() throws Exception {
        String token = invite(owner, EMAIL);
        long id = latestInvitation();

        revoke(owner, id).andExpect(status().isNoContent()).andExpect(content().string(""));
        // Idempotent.
        revoke(owner, id).andExpect(status().isNoContent());

        postAs(null, "/api/public/invitations/" + token + "/accept", passwordBody(PASSWORD))
                .andExpect(error(409, "INVITATION_ALREADY_USED"));
    }

    @Test
    void doesNotRevokeAnAcceptedForeignOrMissingInvitation() throws Exception {
        addStaff(owner, EMAIL);
        long accepted = latestInvitation();
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        invite(other, "reception@laurier.ca");
        long foreign = latestInvitation();

        revoke(owner, accepted).andExpect(error(409, "INVITATION_ALREADY_USED"));
        revoke(owner, foreign).andExpect(error(404, "NOT_FOUND"));
        revoke(owner, 999_999).andExpect(error(404, "NOT_FOUND"));
        assertThat(jdbc.queryForObject("SELECT status FROM staff_invitations WHERE id = ?", String.class, foreign))
                .isEqualTo("PENDING");
    }

    @Test
    void removesAStaffMember() throws Exception {
        addStaff(owner, EMAIL);
        long id = userId(EMAIL);

        remove(id).andExpect(status().isNoContent()).andExpect(content().string(""));
        remove(id).andExpect(error(404, "NOT_FOUND"));

        postAs(null, "/api/auth/login", "{\"email\": \"" + EMAIL + "\", \"password\": \"" + PASSWORD + "\"}")
                .andExpect(error(401, "INVALID_CREDENTIALS"));
        // The email is free again.
        addStaff(owner, EMAIL);
    }

    @Test
    void doesNotRemoveAnOwnerOrSomeoneElsesStaff() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        addStaff(other, "reception@laurier.ca");
        jdbc.update("INSERT INTO users (clinic_id, email, password_hash, role) VALUES (?, 'associe@rosemont.ca', 'x', "
                + "'OWNER')", owner.clinicId());

        remove(userId("admin@rosemont.ca")).andExpect(error(400, "BAD_REQUEST"));
        remove(userId("associe@rosemont.ca")).andExpect(error(400, "BAD_REQUEST"));
        remove(userId("reception@laurier.ca")).andExpect(error(404, "NOT_FOUND"));
        remove(999_999).andExpect(error(404, "NOT_FOUND"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(4);
    }

    private ResultActions inviteAgain(String email) throws Exception {
        return postAs(owner.token(), owner.path("/staff/invitations"), emailBody(email));
    }

    private ResultActions revoke(Session session, long invitationId) throws Exception {
        return send(delete(session.path("/staff/invitations/" + invitationId)), session.token(), null);
    }

    private ResultActions remove(long userId) throws Exception {
        return send(delete(owner.path("/staff/" + userId)), owner.token(), null);
    }

    private long latestInvitation() {
        return jdbc.queryForObject("SELECT MAX(id) FROM staff_invitations", Long.class);
    }

    private long userId(String email) {
        return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
    }
}
