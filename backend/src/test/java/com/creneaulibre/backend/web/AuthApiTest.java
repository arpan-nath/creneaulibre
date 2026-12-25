package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class AuthApiTest extends ApiTestSupport {

    private static final String REGISTER = "/api/auth/register";
    private static final String LOGIN = "/api/auth/login";

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void registerCreatesTheClinicItsOwnerAndTheDefaultService() throws Exception {
        postAs(null, REGISTER, registerBody("Clinique Cœur-Santé", " Admin@Rosemont.ca ", PASSWORD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$.token", matchesPattern("[\\w-]+\\.[\\w-]+\\.[\\w-]+")))
                .andExpect(jsonPath("$.clinicId").isNumber())
                .andExpect(jsonPath("$.clinicSlug").value("clinique-coeur-sante"))
                .andExpect(jsonPath("$.clinicName").value("Clinique Cœur-Santé"))
                .andExpect(jsonPath("$.email").value("admin@rosemont.ca"))
                .andExpect(jsonPath("$.role").value("OWNER"));

        assertThat(jdbc.queryForMap("SELECT name, slug, contact_email FROM clinics")).containsAllEntriesOf(Map.of(
                "name", "Clinique Cœur-Santé",
                "slug", "clinique-coeur-sante",
                "contact_email", "admin@rosemont.ca"));
        assertThat(jdbc.queryForObject("SELECT calendar_feed_token FROM clinics", String.class)).matches("[0-9a-f]{64}");
        Map<String, Object> user = jdbc.queryForMap("SELECT email, password_hash, role FROM users");
        assertThat(user).containsEntry("email", "admin@rosemont.ca").containsEntry("role", "OWNER");
        assertThat((String) user.get("password_hash")).startsWith("$2").doesNotContain(PASSWORD);
        assertThat(jdbc.queryForMap("SELECT name, duration_minutes FROM services"))
                .containsEntry("name", "Consultation générale").containsEntry("duration_minutes", 30);
    }

    @Test
    void registerRejectsAKnownEmailWithoutLeavingAClinicBehind() throws Exception {
        register("Clinique Rosemont", "admin@rosemont.ca");

        postAs(null, REGISTER, registerBody("Autre clinique", "ADMIN@rosemont.ca", PASSWORD))
                .andExpect(error(409, "EMAIL_ALREADY_EXISTS"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM clinics", Integer.class)).isEqualTo(1);
    }

    @Test
    void registerRejectsAClinicNameWithTheSameSlug() throws Exception {
        register("Clinique Rosemont", "admin@rosemont.ca");

        postAs(null, REGISTER, registerBody("clinique  ROSEMONT", "autre@rosemont.ca", PASSWORD))
                .andExpect(error(409, "CLINIC_SLUG_EXISTS"));
    }

    @ParameterizedTest
    @CsvSource({
            "'', a@b.ca, motdepasse, nom de la clinique",
            "Clinique, '', motdepasse, courriel",
            "Clinique, pas-un-courriel, motdepasse, courriel",
            "Clinique, a@b, motdepasse, courriel",
            "Clinique, a@b.ca, court12, 8 caractères"})
    void registerValidatesTheBody(String clinicName, String email, String password, String expected) throws Exception {
        postAs(null, REGISTER, registerBody(clinicName, email, password))
                .andExpect(error(400, "VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message", containsString(expected)));
    }

    /** 40 « é » : 40 caractères, mais 80 octets. */
    @Test
    void registerRejectsAPasswordBeyondTheBcryptLimit() throws Exception {
        postAs(null, REGISTER, registerBody("Clinique", "a@b.ca", "é".repeat(40)))
                .andExpect(error(400, "VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message", containsString("72 octets")));
    }

    @ParameterizedTest
    @ValueSource(strings = {REGISTER, LOGIN})
    void rejectsMissingFieldsAndUnreadableJson(String path) throws Exception {
        postAs(null, path, "{}").andExpect(error(400, "VALIDATION_ERROR"));
        postAs(null, path, "{pas du json").andExpect(error(400, "MALFORMED_REQUEST"));
        postAs(null, path, null).andExpect(error(400, "MALFORMED_REQUEST"));
    }

    @Test
    void loginReturnsAUsableToken() throws Exception {
        Session session = register("Clinique Rosemont", "admin@rosemont.ca");

        String token = read(postAs(null, LOGIN, loginBody("Admin@rosemont.ca", PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$.clinicId").value(session.clinicId()))
                .andExpect(jsonPath("$.clinicSlug").value("clinique-rosemont"))
                .andExpect(jsonPath("$.clinicName").value("Clinique Rosemont"))
                .andExpect(jsonPath("$.email").value("admin@rosemont.ca"))
                .andExpect(jsonPath("$.role").value("OWNER")))
                .get("token").asText();

        getAs(token, session.path("/services")).andExpect(status().isOk());
    }

    @Test
    void loginGivesTheSameRefusalForABadPasswordAndAnUnknownEmail() throws Exception {
        register("Clinique Rosemont", "admin@rosemont.ca");

        String badPassword = read(postAs(null, LOGIN, loginBody("admin@rosemont.ca", "mauvais-mot-de-passe"))
                .andExpect(error(401, "INVALID_CREDENTIALS"))).toString();
        String unknownEmail = read(postAs(null, LOGIN, loginBody("inconnu@rosemont.ca", PASSWORD))
                .andExpect(error(401, "INVALID_CREDENTIALS"))).toString();
        assertThat(unknownEmail).isEqualTo(badPassword);

        postAs(null, LOGIN, loginBody("admin@rosemont.ca", "x".repeat(200)))
                .andExpect(error(401, "INVALID_CREDENTIALS"));
    }

    private static String registerBody(String clinicName, String email, String password) {
        return """
                {"clinicName": "%s", "email": "%s", "password": "%s"}
                """.formatted(clinicName, email, password);
    }

    private static String loginBody(String email, String password) {
        return """
                {"email": "%s", "password": "%s"}
                """.formatted(email, password);
    }
}
