package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.TestData;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

/** Invitation page and account creation, without authentication (contract v1.5, section 10). */
class PublicInvitationApiTest extends ApiTestSupport {

    private static final String EMAIL = "reception@rosemont.ca";
    private static final String PAST = "2027-01-15 11:59:59";
    private static final String NOW_SQL = "2027-01-15 12:00:00";
    private static final String FUTURE = "2027-01-15 12:00:01";

    @Autowired
    private JdbcTemplate jdbc;

    private Session owner;
    private String token;

    @BeforeEach
    void inviteStaff() throws Exception {
        owner = register("Clinique Rosemont", "admin@rosemont.ca");
        token = invite(owner, EMAIL);
    }

    @ParameterizedTest
    @CsvSource({
            "PENDING,  " + FUTURE + ",  PENDING",
            "PENDING,  " + NOW_SQL + ", EXPIRED",
            "EXPIRED,  " + PAST + ",    EXPIRED",
            "ACCEPTED, " + PAST + ",    ACCEPTED",
            "REVOKED,  " + PAST + ",    REVOKED"})
    void showsTheEffectiveStatus(String stored, String expiresAt, String displayed) throws Exception {
        set(stored, expiresAt);

        getAs(null, "/api/public/invitations/" + token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.clinicName").value("Clinique Rosemont"))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.role").value("STAFF"))
                .andExpect(jsonPath("$.status").value(displayed))
                .andExpect(jsonPath("$.expiresAt").value(expiresAt.replace(' ', 'T') + "Z"));
    }

    @Test
    void acceptingCreatesAStaffUserWithASession() throws Exception {
        ResultActions result = accept(token, PASSWORD)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$.clinicId").value(owner.clinicId()))
                .andExpect(jsonPath("$.clinicSlug").value("clinique-rosemont"))
                .andExpect(jsonPath("$.clinicName").value("Clinique Rosemont"))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.role").value("STAFF"));

        String jwt = read(result).get("token").asText();
        assertThat(result.andReturn().getResponse().getHeader(HttpHeaders.SET_COOKIE))
                .startsWith("creneaulibre_session=" + jwt + ";")
                .contains("HttpOnly", "SameSite=Lax", "Path=/api", "Max-Age=86400");
        getAs(jwt, owner.path("/slots")).andExpect(status().isOk());

        Map<String, Object> user = jdbc.queryForMap("SELECT clinic_id, password_hash, role FROM users WHERE email = ?",
                EMAIL);
        assertThat(user).containsEntry("clinic_id", owner.clinicId()).containsEntry("role", "STAFF");
        assertThat((String) user.get("password_hash")).startsWith("$2");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM staff_invitations WHERE status = 'ACCEPTED' "
                + "AND accepted_at = '" + NOW_SQL + "'", Integer.class)).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "court12", "        ",
            // 40 characters but 80 bytes, beyond the BCrypt limit.
            "éééééééééééééééééééééééééééééééééééééééé"})
    void refusesAnInvalidPassword(String password) throws Exception {
        accept(token, password).andExpect(error(400, "VALIDATION_ERROR"));
        postAs(null, "/api/public/invitations/" + token + "/accept", "{}").andExpect(error(400, "VALIDATION_ERROR"));
        assertNoStaff();
    }

    @Test
    void unknownTokensAreNotFound() throws Exception {
        getAs(null, "/api/public/invitations/" + TestData.newToken()).andExpect(error(404, "NOT_FOUND"));
        accept(TestData.newToken(), PASSWORD).andExpect(error(404, "NOT_FOUND"));
    }

    @ParameterizedTest
    @CsvSource({
            "ACCEPTED, " + FUTURE + ",  409, INVITATION_ALREADY_USED",
            "ACCEPTED, " + PAST + ",    409, INVITATION_ALREADY_USED",
            "REVOKED,  " + FUTURE + ",  409, INVITATION_ALREADY_USED",
            "REVOKED,  " + PAST + ",    409, INVITATION_ALREADY_USED",
            "EXPIRED,  " + FUTURE + ",  410, INVITATION_EXPIRED",
            "PENDING,  " + NOW_SQL + ", 410, INVITATION_EXPIRED"})
    void refusesClosedInvitations(String stored, String expiresAt, int httpStatus, String code) throws Exception {
        set(stored, expiresAt);

        accept(token, PASSWORD)
                .andExpect(error(httpStatus, code))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        assertNoStaff();
    }

    @Test
    void refusesAnEmailRegisteredSinceTheInvitation() throws Exception {
        register("Clinique Laurier", EMAIL);

        accept(token, PASSWORD).andExpect(error(409, "EMAIL_ALREADY_EXISTS"));
        assertThat(jdbc.queryForObject("SELECT status FROM staff_invitations", String.class)).isEqualTo("PENDING");

        // The state of the invitation comes first.
        set("PENDING", PAST);
        accept(token, PASSWORD).andExpect(error(410, "INVITATION_EXPIRED"));
    }

    private ResultActions accept(String invitation, String password) throws Exception {
        return postAs(null, "/api/public/invitations/" + invitation + "/accept", passwordBody(password));
    }

    private void set(String status, String expiresAt) {
        jdbc.update("UPDATE staff_invitations SET status = ?, expires_at = '" + expiresAt + "'", status);
    }

    private void assertNoStaff() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role = 'STAFF'", Integer.class)).isZero();
    }
}
