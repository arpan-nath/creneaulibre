package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

/** Identical requests sent at the same time; each one commits its own transaction. */
class Phase3ConcurrencyTest extends ApiTestSupport {

    private static final int THREADS = 12;

    @Autowired
    private JdbcTemplate jdbc;

    @RepeatedTest(5)
    void anInvitationIsAcceptedOnce() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        String token = invite(owner, "reception@rosemont.ca");

        List<String> outcomes = concurrently(() ->
                postAs(null, "/api/public/invitations/" + token + "/accept", passwordBody(PASSWORD)));

        assertOneWinner(outcomes, "201", "409 INVITATION_ALREADY_USED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role = 'STAFF'", Integer.class)).isEqualTo(1);
    }

    @RepeatedTest(3)
    void anEmailIsInvitedOnce() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");

        List<String> outcomes = concurrently(() -> postAs(
                owner.token(), owner.path("/staff/invitations"), emailBody("reception@rosemont.ca")));

        assertOneWinner(outcomes, "201", "409 INVITATION_ALREADY_PENDING");
    }

    @RepeatedTest(3)
    void aCalendarIsImportedOnce() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        String body = """
                {"serviceId": %d, "practitionerName": "Dr. Roy", "icsContent": "BEGIN:VCALENDAR\\nBEGIN:VEVENT\\n\
                DTSTART:20270116T140000Z\\nDTEND:20270116T143000Z\\nEND:VEVENT\\nEND:VCALENDAR"}
                """.formatted(owner.serviceId());

        List<String> outcomes = concurrently(() ->
                postAs(owner.token(), owner.path("/calendar/import-ics"), body));

        assertThat(outcomes).containsOnly("200");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM slots", Integer.class)).isEqualTo(1);
    }

    /** Clinics created before v1.5 have no token: the first readers must all get the same one. */
    @RepeatedTest(3)
    void aMissingFeedTokenIsGeneratedOnce() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        jdbc.update("UPDATE clinics SET calendar_feed_token = NULL");
        List<String> tokens = Collections.synchronizedList(new ArrayList<>());

        concurrently(() -> {
            ResultActions result = getAs(owner.token(), owner.path("/calendar"));
            tokens.add(read(result).get("token").asText());
            return result;
        });

        assertThat(tokens).hasSize(THREADS);
        assertThat(tokens).containsOnly(
                jdbc.queryForObject("SELECT calendar_feed_token FROM clinics", String.class));
    }

    private static void assertOneWinner(List<String> outcomes, String success, String refusal) {
        assertThat(outcomes).filteredOn(success::equals).hasSize(1);
        assertThat(outcomes).filteredOn(refusal::equals).hasSize(THREADS - 1);
    }

    /** @return the HTTP status of each answer, followed by its error code if any */
    private List<String> concurrently(Callable<ResultActions> request) throws Exception {
        CyclicBarrier start = new CyclicBarrier(THREADS);
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    ResultActions result = request.call();
                    JsonNode body = read(result);
                    int status = result.andReturn().getResponse().getStatus();
                    return body.has("code") ? status + " " + body.get("code").asText() : Integer.toString(status);
                }));
            }
            List<String> outcomes = new ArrayList<>();
            for (Future<String> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }
}
