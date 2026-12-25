package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

class SecurityApiTest extends ApiTestSupport {

    private static final String FRONTEND = "http://localhost:3000";

    @Value("${app.jwt.secret}")
    private String secret;

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/clinics/1/services", "/api/clinics/1/slots", "/api/clinics/1/waitlist", "/api/inconnu"})
    void requiresAToken(String path) throws Exception {
        getAs(null, path)
                .andExpect(error(401, "UNAUTHORIZED"))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        postAs(null, path, "{}").andExpect(error(401, "UNAUTHORIZED"));
    }

    @Test
    void acceptsOnlyAnUnexpiredTokenSignedWithOurKey() throws Exception {
        Session session = register("Clinique Rosemont", "admin@rosemont.ca");
        String path = session.path("/services");
        JWTClaimsSet valid = claims(session.clinicId(), NOW.plusSeconds(1));

        getAs(signed(secret, valid), path).andExpect(status().isOk());
        getAs("pas-un-jwt", path).andExpect(error(401, "UNAUTHORIZED"));
        getAs(signed("x" + secret, valid), path).andExpect(error(401, "UNAUTHORIZED"));
        getAs(new PlainJWT(valid).serialize(), path).andExpect(error(401, "UNAUTHORIZED"));
        getAs(signed(secret, claims(session.clinicId(), NOW.minusSeconds(1))), path)
                .andExpect(error(401, "UNAUTHORIZED"));
    }

    @Test
    void refusesEveryRouteOfAnotherClinic() throws Exception {
        Session mine = register("Clinique Rosemont", "admin@rosemont.ca");
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        long otherSlot = createdId(postAs(other.token(), other.path("/slots"),
                slotBody(other.serviceId(), "2027-01-16T14:30:00Z", "2027-01-16T15:00:00Z")));

        for (String resource : new String[] {"/services", "/slots", "/waitlist"}) {
            getAs(mine.token(), other.path(resource)).andExpect(error(403, "FORBIDDEN"));
            postAs(mine.token(), other.path(resource), "{}").andExpect(error(403, "FORBIDDEN"));
        }
        postAs(mine.token(), other.path("/slots/" + otherSlot + "/cancel"), null)
                .andExpect(error(403, "FORBIDDEN"));
        getAs(mine.token(), "/api/clinics/999999/slots").andExpect(error(403, "FORBIDDEN"));
        getAs(mine.token(), "/api/clinics/abc/slots").andExpect(error(403, "FORBIDDEN"));

        getAs(other.token(), other.path("/slots")).andExpect(jsonPath("$[0].status").value("BOOKED"));
    }

    @Test
    void publicRoutesIgnoreAStaleToken() throws Exception {
        getAs("perime", "/api/health").andExpect(status().isOk());
        getAs("perime", "/api/public/offers/inconnu").andExpect(error(404, "OFFER_NOT_FOUND"));
        getAs("perime", "/api/public/clinics/inconnue").andExpect(error(404, "NOT_FOUND"));
        postAs("perime", "/api/public/clinics/inconnue/waitlist", "{}").andExpect(error(400, "VALIDATION_ERROR"));
        postAs("perime", "/api/auth/login", "{}").andExpect(error(400, "VALIDATION_ERROR"));
    }

    @Test
    void springMvcErrorsUseTheContractFormat() throws Exception {
        Session session = register("Clinique Rosemont", "admin@rosemont.ca");

        getAs(session.token(), "/api/inconnu").andExpect(error(404, "NOT_FOUND"));
        send(put(session.path("/slots")), session.token(), "{}")
                .andExpect(error(405, "METHOD_NOT_ALLOWED"))
                .andExpect(header().exists(HttpHeaders.ALLOW));
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(error(415, "UNSUPPORTED_MEDIA_TYPE"));
        mockMvc.perform(get("/api/health").accept(MediaType.TEXT_HTML))
                .andExpect(error(406, "NOT_ACCEPTABLE"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/clinics/1/slots", "/api/public/offers/abc/claim",
            "/api/public/clinics/rosemont/waitlist", "/api/auth/login"})
    void answersPreflightsWithoutAToken(String path) throws Exception {
        mockMvc.perform(options(path)
                        .header(HttpHeaders.ORIGIN, FRONTEND)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, Matchers.containsString("POST")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
                        Matchers.containsStringIgnoringCase("authorization")));
    }

    @Test
    void answersTheDeletePreflight() throws Exception {
        mockMvc.perform(options("/api/clinics/1/staff/2")
                        .header(HttpHeaders.ORIGIN, FRONTEND)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "DELETE"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, Matchers.containsString("DELETE")));
    }

    /** Sans cet en-tête sur les erreurs aussi, le navigateur cacherait { code, message } au frontend. */
    @Test
    void exposesResponsesAndErrorsToTheFrontend() throws Exception {
        mockMvc.perform(get("/api/health").header(HttpHeaders.ORIGIN, FRONTEND))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND));
        mockMvc.perform(get("/api/clinics/1/slots").header(HttpHeaders.ORIGIN, FRONTEND))
                .andExpect(error(401, "UNAUTHORIZED"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND));
    }

    @Test
    void refusesOtherOrigins() throws Exception {
        mockMvc.perform(get("/api/health").header(HttpHeaders.ORIGIN, "https://malveillant.example"))
                .andExpect(error(403, "CORS_REJECTED"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        mockMvc.perform(options("/api/clinics/1/slots")
                        .header(HttpHeaders.ORIGIN, "https://malveillant.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(error(403, "CORS_REJECTED"));
    }

    private static JWTClaimsSet claims(long clinicId, Instant expiresAt) {
        return new JWTClaimsSet.Builder()
                .subject("1")
                .claim("clinicId", clinicId)
                .expirationTime(Date.from(expiresAt))
                .build();
    }

    private static String signed(String key, JWTClaimsSet claims) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(key));
        return jwt.serialize();
    }
}
