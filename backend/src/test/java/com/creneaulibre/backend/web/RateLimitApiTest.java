package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.ratelimit.RateLimiter;
import java.net.URI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Limits per address, or per token to unsubscribe. The clock is frozen, so the window never slides here (see
 * RateLimiterTest for that).
 */
@TestPropertySource(properties = {
        "app.rate-limit.enabled=true", "spring.datasource.hikari.maximum-pool-size=4"})
class RateLimitApiTest extends ApiTestSupport {

    private static final String IP = "203.0.113.7";
    private static final String OTHER_IP = "203.0.113.8";

    @Autowired
    private RateLimiter limiter;

    @BeforeEach
    void reset() {
        limiter.reset();
    }

    /** Refused requests count too: probing for tokens or passwords is exactly what the limit is for. */
    @ParameterizedTest
    @CsvSource({
            "/api/public/clinics/inconnue/waitlist, 10, 400",
            "/api/auth/login,                       15, 400",
            "/api/auth/register,                    15, 400",
            "/api/auth/demo,                        15, 201",
            "/api/public/invitations/inconnue/accept, 15, 400",
            "/api/public/offers/inconnu/claim,      20, 404"})
    void refusesRequestsBeyondTheLimitOfOneAddress(String path, int limit, int normalStatus) throws Exception {
        for (int i = 0; i < limit; i++) {
            call(path, IP).andExpect(status().is(normalStatus));
        }

        for (int i = 0; i < 2; i++) {
            ResultActions refused = call(path, IP).andExpect(error(429, "TOO_MANY_REQUESTS"));
            assertThat(refused.andReturn().getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
        }
        call(path, OTHER_IP).andExpect(status().is(normalStatus));
    }

    @Test
    void theLimitCoversAllClinicsAndAllTokens() throws Exception {
        for (int i = 0; i < 10; i++) {
            call("/api/public/clinics/clinique-" + i + "/waitlist", IP).andExpect(status().isBadRequest());
        }
        call("/api/public/clinics/clinique-10/waitlist", IP).andExpect(error(429, "TOO_MANY_REQUESTS"));

        for (int i = 0; i < 20; i++) {
            call("/api/public/offers/jeton-" + i + "/claim", IP).andExpect(status().isNotFound());
        }
        call("/api/public/offers/jeton-20/claim", IP).andExpect(error(429, "TOO_MANY_REQUESTS"));
    }

    /** Mail providers unsubscribe many patients from a few shared addresses. */
    @Test
    void theUnsubscriptionsAreLimitedByTokenAndNotByAddress() throws Exception {
        for (int i = 0; i < 20; i++) {
            call("/api/public/unsubscribe/first", IP).andExpect(error(404, "NOT_FOUND"));
        }

        call("/api/public/unsubscribe/first", IP).andExpect(error(429, "TOO_MANY_REQUESTS"))
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"));
        // Neither another address nor another spelling of the URL gives a new allowance.
        call("/api/public/unsubscribe/first", OTHER_IP).andExpect(error(429, "TOO_MANY_REQUESTS"));
        call("/api/public/unsubscribe/first?a=b", IP).andExpect(error(429, "TOO_MANY_REQUESTS"));
        call(URI.create("/api/public/unsubscribe/%66irst"), IP).andExpect(error(429, "TOO_MANY_REQUESTS"));
        for (int i = 0; i < 30; i++) {
            call("/api/public/unsubscribe/other-" + i, IP).andExpect(error(404, "NOT_FOUND"));
        }
        call("/api/public/unsubscribe/second", IP).andExpect(error(404, "NOT_FOUND"));
    }

    @Test
    void theOtherRoutesAreNotLimited() throws Exception {
        for (int i = 0; i < 16; i++) {
            call("/api/auth/login", IP);
        }

        for (int i = 0; i < 30; i++) {
            getAs(null, "/api/public/offers/inconnu").andExpect(error(404, "OFFER_NOT_FOUND"));
            getAs(null, "/api/public/invitations/inconnue").andExpect(error(404, "NOT_FOUND"));
            call("/api/auth/logout", IP).andExpect(status().isNoContent());
        }
        call("/api/auth/register", IP).andExpect(status().isBadRequest());
        call("/api/auth/demo", IP).andExpect(status().isCreated());
    }

    /** Otherwise an attacker would get a fresh allowance by inventing an address for each request. */
    @Test
    void forwardedForIsIgnored() throws Exception {
        for (int i = 0; i < 15; i++) {
            forwarded("198.51.100." + i).andExpect(status().isBadRequest());
        }
        forwarded("198.51.100.99").andExpect(error(429, "TOO_MANY_REQUESTS"));
    }

    /** The browser hides the answer and its Retry-After from the frontend without these headers. */
    @Test
    void theFrontendCanReadTheRefusal() throws Exception {
        for (int i = 0; i < 15; i++) {
            call("/api/auth/login", IP);
        }

        mockMvc.perform(post("/api/auth/login").with(request -> {
                    request.setRemoteAddr(IP);
                    return request;
                }).header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .contentType("application/json").content("{}"))
                .andExpect(error(429, "TOO_MANY_REQUESTS"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, HttpHeaders.RETRY_AFTER));
    }

    private ResultActions forwarded(String address) throws Exception {
        return send(post("/api/auth/login").header("X-Forwarded-For", address), null, "{}");
    }

    private ResultActions call(String path, String ip) throws Exception {
        return call(URI.create(path), ip);
    }

    private ResultActions call(URI path, String ip) throws Exception {
        return send(post(path).with(request -> {
            request.setRemoteAddr(ip);
            return request;
        }), null, "{}");
    }
}
