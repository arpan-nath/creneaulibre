package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

/** GET /api/v1/audit-logs: access, isolation, filters and pagination. */
class AuditLogApiTest extends ApiTestSupport {

    private static final String LOGS = "/api/v1/audit-logs";

    @Autowired
    private JdbcTemplate jdbc;

    private Session owner;

    @BeforeEach
    void registerClinic() throws Exception {
        owner = register("Clinique Rosemont", "admin@rosemont.ca");
    }

    @Test
    void isReservedToOwners() throws Exception {
        Session staff = addStaff(owner, "reception@rosemont.ca");

        getAs(owner.token(), LOGS).andExpect(status().isOk());
        getAs(staff.token(), LOGS).andExpect(error(403, "FORBIDDEN"));
        getAs(null, LOGS).andExpect(error(401, "UNAUTHORIZED"));
    }

    @Test
    void followsTheCurrentRoleOfTheDatabase() throws Exception {
        jdbc.update("UPDATE users SET role = 'STAFF' WHERE email = 'admin@rosemont.ca'");

        getAs(owner.token(), LOGS).andExpect(error(403, "FORBIDDEN"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    void isAppendOnly(String method) throws Exception {
        Session staff = addStaff(owner, "reception@rosemont.ca");
        long id = log(owner, "SLOT_CREATED", "SLOT", 1, "2027-01-15 10:00:00");
        var before = jdbc.queryForList("SELECT * FROM audit_logs ORDER BY id");
        HttpMethod verb = HttpMethod.valueOf(method);

        send(request(verb, LOGS), owner.token(), "{}").andExpect(error(405, "METHOD_NOT_ALLOWED"));
        send(request(verb, LOGS + "/" + id), owner.token(), "{}").andExpect(error(404, "NOT_FOUND"));
        for (String path : new String[] {LOGS, LOGS + "/" + id}) {
            send(request(verb, path), staff.token(), "{}").andExpect(error(403, "FORBIDDEN"));
            send(request(verb, path), null, "{}").andExpect(error(401, "UNAUTHORIZED"));
        }

        assertThat(jdbc.queryForList("SELECT * FROM audit_logs ORDER BY id")).isEqualTo(before);
    }

    @Test
    void neverShowsTheLogsOfAnotherClinic() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        log(owner, "SLOT_CREATED", "SLOT", 1, "2027-01-15 10:00:00");
        log(other, "SLOT_CREATED", "SLOT", 2, "2027-01-15 10:00:00");

        assertEntities(owner, "", 1);
        assertEntities(other, "", 2);
        // An unknown parameter: ignored.
        assertEntities(owner, "?clinicId=" + other.clinicId(), 1);
        assertEntities(owner, "?entityType=SLOT&action=SLOT_CREATED&clinicId=" + other.clinicId(), 1);
    }

    @Test
    void returnsTheDocumentedFormat() throws Exception {
        Long userId = jdbc.queryForObject("SELECT id FROM users", Long.class);
        jdbc.update("""
                INSERT INTO audit_logs (clinic_id, actor_user_id, actor_email, actor_role, action, entity_type,
                    entity_id, metadata_json, created_at)
                VALUES (?, ?, 'admin@rosemont.ca', 'OWNER', 'SERVICE_PRICE_CHANGED', 'SERVICE', 10,
                    '{"oldPriceCents":10000,"newPriceCents":12500,"serviceName":"Nettoyage"}', '2027-01-15 10:00:00')
                """, owner.clinicId(), userId);

        getAs(owner.token(), LOGS).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(25))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].length()").value(9))
                .andExpect(jsonPath("$.items[0].id").isNumber())
                .andExpect(jsonPath("$.items[0].action").value("SERVICE_PRICE_CHANGED"))
                .andExpect(jsonPath("$.items[0].entityType").value("SERVICE"))
                .andExpect(jsonPath("$.items[0].entityId").value(10))
                .andExpect(jsonPath("$.items[0].actorUserId").value(userId))
                .andExpect(jsonPath("$.items[0].actorEmail").value("admin@rosemont.ca"))
                .andExpect(jsonPath("$.items[0].actorRole").value("OWNER"))
                .andExpect(jsonPath("$.items[0].metadata.length()").value(3))
                .andExpect(jsonPath("$.items[0].metadata.oldPriceCents").value(10000))
                .andExpect(jsonPath("$.items[0].metadata.newPriceCents").value(12500))
                .andExpect(jsonPath("$.items[0].metadata.serviceName").value("Nettoyage"))
                .andExpect(jsonPath("$.items[0].createdAt").value("2027-01-15T10:00:00Z"));
    }

    @Test
    void returnsNullForAMissingActorAndMetadata() throws Exception {
        log(owner, "SLOT_CREATED", "SLOT", 1, "2027-01-15 10:00:00");

        getAs(owner.token(), LOGS).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].length()").value(9))
                .andExpect(jsonPath("$.items[0].actorUserId").value(nullValue()))
                .andExpect(jsonPath("$.items[0].actorEmail").value(nullValue()))
                .andExpect(jsonPath("$.items[0].actorRole").value(nullValue()))
                .andExpect(jsonPath("$.items[0].metadata").value(nullValue()));
    }

    @Test
    void isEmptyWithoutLogs() throws Exception {
        getAs(owner.token(), LOGS).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void sortsByDateThenIdMostRecentFirst() throws Exception {
        log(owner, "SLOT_CREATED", "SLOT", 1, "2027-01-15 11:00:00");
        log(owner, "SLOT_CREATED", "SLOT", 2, "2027-01-15 10:00:00");
        log(owner, "SLOT_CREATED", "SLOT", 3, "2027-01-15 11:00:00");
        log(owner, "SLOT_CREATED", "SLOT", 4, "2027-01-15 12:00:00");

        assertEntities(owner, "", 4, 3, 1, 2);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
            "action=SLOT_CREATED                                                     | 4 1",
            "entityType=SLOT                                                         | 4 2 1",
            "action=SLOT_CREATED&entityType=SERVICE                                  | -",
            "action=UNKNOWN                                                          | -",
            // Blank filters are the same as no filter.
            "action=&entityType=&from=&to=                                           | 4 3 2 1",
            // Both bounds are inclusive.
            "from=2027-01-15T11:00:00Z                                               | 4 3 2",
            "from=2027-01-15T11:00:01Z                                               | 4 3",
            "to=2027-01-15T11:00:00Z                                                 | 2 1",
            "to=2027-01-15T10:59:59Z                                                 | 1",
            "from=2027-01-15T11:00:00Z&to=2027-01-15T12:00:00Z                       | 3 2",
            "from=2027-01-15T13:00:00Z&to=2027-01-15T10:00:00Z                       | -",
            "entityType=SLOT&from=2027-01-15T11:00:00Z&to=2027-01-15T13:00:00Z       | 4 2",
            "action=SLOT_CREATED&entityType=SLOT&from=2027-01-15T11:00:00Z&to=2027-01-15T13:00:00Z | 4"})
    void combinesTheFilters(String query, String expected) throws Exception {
        log(owner, "SLOT_CREATED", "SLOT", 1, "2027-01-15 10:00:00");
        log(owner, "SLOT_CANCELLED", "SLOT", 2, "2027-01-15 11:00:00");
        log(owner, "SERVICE_CREATED", "SERVICE", 3, "2027-01-15 12:00:00");
        log(owner, "SLOT_CREATED", "SLOT", 4, "2027-01-15 13:00:00");

        assertEntities(owner, "?" + query, expected == null
                ? new int[0]
                : Stream.of(expected.split(" ")).mapToInt(Integer::parseInt).toArray());
    }

    @Test
    void paginatesTheFilteredLogs() throws Exception {
        for (int i = 1; i <= 5; i++) {
            log(owner, "SLOT_CREATED", "SLOT", i, "2027-01-15 10:00:00");
            log(owner, "SERVICE_CREATED", "SERVICE", 100 + i, "2027-01-15 10:00:00");
        }

        assertEntities(owner, "?action=SLOT_CREATED&page=0&size=2", 5, 4);
        assertEntities(owner, "?action=SLOT_CREATED&page=1&size=2", 3, 2);
        assertEntities(owner, "?action=SLOT_CREATED&page=2&size=2", 1);
        assertEntities(owner, "?action=SLOT_CREATED&page=3&size=2");
        getAs(owner.token(), LOGS + "?action=SLOT_CREATED&page=1&size=2")
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));
    }

    @ParameterizedTest
    @CsvSource({"'', 25, 5", "?size=100, 100, 2", "?size=101, 100, 2", "?size=99999999999, 100, 2"})
    void limitsTheSizeOfAPage(String query, int size, int totalPages) throws Exception {
        for (int i = 1; i <= 101; i++) {
            log(owner, "SLOT_CREATED", "SLOT", i, "2027-01-15 10:00:00");
        }

        getAs(owner.token(), LOGS + query).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(size))
                .andExpect(jsonPath("$.size").value(size))
                .andExpect(jsonPath("$.totalElements").value(101))
                .andExpect(jsonPath("$.totalPages").value(totalPages));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "page=x", "page=1.5", "page=99999999999", "page=2147483647", "size=0", "size=-1",
            "size=x", "from=hier", "from=2027-01-15", "from=2027-01-15T10:00:00", "to=1736935200",
            "to=2027-13-01T00:00:00Z", "to=%2B1000000000-12-31T00:00:00Z"})
    void refusesInvalidParameters(String query) throws Exception {
        send(request(HttpMethod.GET, URI.create(LOGS + "?" + query)), owner.token(), null)
                .andExpect(error(400, "BAD_REQUEST"));
    }

    private void assertEntities(Session session, String query, int... entityIds) throws Exception {
        // As a URI: MockMvc would encode a string again.
        ResultActions result = send(request(HttpMethod.GET, URI.create(LOGS + query)), session.token(), null)
                .andExpect(status().isOk());
        if (entityIds.length == 0) {
            result.andExpect(jsonPath("$.items").isEmpty());
        } else {
            result.andExpect(jsonPath("$.items[*].entityId",
                    contains(IntStream.of(entityIds).boxed().toArray(Integer[]::new))));
        }
    }

    /** @return the id of the new log, without actor nor metadata */
    private long log(Session session, String action, String entityType, long entityId, String createdAt) {
        jdbc.update("""
                INSERT INTO audit_logs (clinic_id, action, entity_type, entity_id, created_at) VALUES (?, ?, ?, ?, ?)
                """, session.clinicId(), action, entityType, entityId, createdAt);
        return jdbc.queryForObject("SELECT MAX(id) FROM audit_logs", Long.class);
    }
}
