package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Appels HTTP de bout en bout (filtres de sécurité compris), avec de vrais JWT. */
@IntegrationTest
abstract class ApiTestSupport {

    static final String PASSWORD = "motdepasse-solide";

    static final String DEMO_BILLING_MESSAGE =
            "La facturation Stripe n'est pas disponible sur un compte de démonstration. "
            + "Créez un compte clinique pour activer un abonnement.";

    /** Clinique inscrite par l'API, avec son jeton et son service par défaut. */
    record Session(String token, long clinicId, long serviceId) {
        String path(String suffix) {
            return "/api/clinics/" + clinicId + suffix;
        }
    }

    @Autowired
    MockMvc mockMvc;

    @Autowired
    TestData data;

    @Autowired
    ObjectMapper json;

    @BeforeEach
    @AfterEach
    void clear() {
        data.clear();
    }

    Session register(String clinicName, String email) throws Exception {
        JsonNode auth = read(send(post("/api/auth/register"), null, """
                {"clinicName": "%s", "email": "%s", "password": "%s"}
                """.formatted(clinicName, email, PASSWORD)).andExpect(status().isCreated()));
        String token = auth.get("token").asText();
        long clinicId = auth.get("clinicId").asLong();
        JsonNode services = read(getAs(token, "/api/clinics/" + clinicId + "/services").andExpect(status().isOk()));
        assertThat(services).hasSize(1);
        return new Session(token, clinicId, services.get(0).get("id").asLong());
    }

    /** Opens a public demo; the session refers to its first service. */
    Session demo() throws Exception {
        JsonNode auth = read(postAs(null, "/api/auth/demo", null).andExpect(status().isCreated()));
        long clinicId = auth.get("clinicId").asLong();
        String token = auth.get("token").asText();
        long serviceId = read(getAs(token, "/api/clinics/" + clinicId + "/services")).get(0).get("id").asLong();
        return new Session(token, clinicId, serviceId);
    }

    /** Accepts an invitation of the owner, and returns the session of the new STAFF user in the same clinic. */
    Session addStaff(Session owner, String email) throws Exception {
        String token = invite(owner, email);
        JsonNode auth = read(postAs(null, "/api/public/invitations/" + token + "/accept", passwordBody(PASSWORD))
                .andExpect(status().isCreated()));
        return new Session(auth.get("token").asText(), owner.clinicId(), owner.serviceId());
    }

    /** @return the token of the invitation, taken from its link */
    String invite(Session owner, String email) throws Exception {
        String url = read(postAs(owner.token(), owner.path("/staff/invitations"), emailBody(email))
                .andExpect(status().isCreated())).get("inviteUrl").asText();
        return url.substring(url.lastIndexOf('/') + 1);
    }

    static String emailBody(String email) {
        return "{\"email\": \"" + email + "\"}";
    }

    static String passwordBody(String password) {
        return "{\"password\": \"" + password + "\"}";
    }

    ResultActions getAs(String token, String path) throws Exception {
        return send(get(path), token, null);
    }

    ResultActions postAs(String token, String path, String body) throws Exception {
        return send(post(path), token, body);
    }

    ResultActions send(MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(request);
    }

    /** Lit la réponse d'une création et renvoie son id. */
    long createdId(ResultActions result) throws Exception {
        return read(result.andExpect(status().isCreated())).get("id").asLong();
    }

    JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** Exactement { code, message }, rien de plus. */
    static ResultMatcher error(int httpStatus, String code) {
        return ResultMatcher.matchAll(
                status().is(httpStatus),
                content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON),
                jsonPath("$.length()").value(2),
                jsonPath("$.code").value(code),
                jsonPath("$.message").isNotEmpty());
    }

    String slotBody(long serviceId, String startsAt, String endsAt) {
        return """
                {"serviceId": %d, "practitionerName": "Dr. Tremblay", "startsAt": "%s", "endsAt": "%s"}
                """.formatted(serviceId, startsAt, endsAt);
    }

    String entryBody(long serviceId, String patientName) {
        return """
                {"serviceId": %d, "patientName": "%s", "patientEmail": "p@example.com", "notifyChannel": "EMAIL",
                 "emailConsentAttested": true}
                """.formatted(serviceId, patientName);
    }
}
