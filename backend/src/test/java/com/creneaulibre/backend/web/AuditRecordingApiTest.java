package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.dto.CreateServiceRequest;
import com.creneaulibre.backend.service.ServiceCatalogService;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/** What each operation records in the audit log, and the update of a service. The clock is at 2027-01-15T12:00:00Z. */
class AuditRecordingApiTest extends ApiTestSupport {

    private static final String OWNER = "admin@rosemont.ca";
    private static final String STAFF = "reception@rosemont.ca";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private ServiceCatalogService catalog;

    private Session owner;

    @BeforeEach
    void registerClinic() throws Exception {
        owner = register("Clinique Rosemont", OWNER);
    }

    @Test
    void recordsTheCreationOfAService() throws Exception {
        long id = createService("Nettoyage", 30, 10_000);

        JsonNode log = onlyLog();
        assertLog(log, "SERVICE_CREATED", "SERVICE", id, """
                {"serviceName": "Nettoyage", "durationMinutes": 30, "priceCents": 10000}""");
        assertActor(log, OWNER, "OWNER");
        assertThat(log.get("createdAt").asText()).isEqualTo("2027-01-15T12:00:00Z");
    }

    @Test
    void recordsOnlyThePriceChangeWhenOnlyThePriceChanges() throws Exception {
        long id = createService("Nettoyage", 30, 10_000);
        forgetLogs();

        update(owner, id, "Nettoyage", 30, 12_500).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.clinicId").value(owner.clinicId()))
                .andExpect(jsonPath("$.name").value("Nettoyage"))
                .andExpect(jsonPath("$.durationMinutes").value(30))
                .andExpect(jsonPath("$.priceCents").value(12_500));

        JsonNode log = onlyLog();
        assertLog(log, "SERVICE_PRICE_CHANGED", "SERVICE", id, """
                {"oldPriceCents": 10000, "newPriceCents": 12500, "serviceName": "Nettoyage"}""");
        assertActor(log, OWNER, "OWNER");
    }

    @Test
    void recordsBothTheUpdateAndThePriceChange() throws Exception {
        long id = createService("Nettoyage", 30, 10_000);
        forgetLogs();

        update(owner, id, "Détartrage", 45, 12_500).andExpect(status().isOk());

        JsonNode logs = logs();
        assertThat(logs).hasSize(2);
        assertLog(logs.get(0), "SERVICE_PRICE_CHANGED", "SERVICE", id, """
                {"oldPriceCents": 10000, "newPriceCents": 12500, "serviceName": "Détartrage"}""");
        assertLog(logs.get(1), "SERVICE_UPDATED", "SERVICE", id, """
                {"serviceName": "Détartrage", "oldName": "Nettoyage", "newName": "Détartrage",
                 "oldDurationMinutes": 30, "newDurationMinutes": 45}""");
        assertActor(logs.get(0), OWNER, "OWNER");
        assertActor(logs.get(1), OWNER, "OWNER");
    }

    @Test
    void recordsOnlyTheFieldsThatChanged() throws Exception {
        long id = createService("Nettoyage", 30, 10_000);
        forgetLogs();

        update(owner, id, "Détartrage", 30, 10_000).andExpect(status().isOk());
        assertLog(onlyLog(), "SERVICE_UPDATED", "SERVICE", id, """
                {"serviceName": "Détartrage", "oldName": "Nettoyage", "newName": "Détartrage"}""");
        forgetLogs();

        update(owner, id, "Détartrage", 45, 10_000).andExpect(status().isOk());
        assertLog(onlyLog(), "SERVICE_UPDATED", "SERVICE", id, """
                {"serviceName": "Détartrage", "oldDurationMinutes": 30, "newDurationMinutes": 45}""");
    }

    @Test
    void recordsAPriceThatIsAddedOrRemoved() throws Exception {
        long id = createService("Nettoyage", 30, null);
        forgetLogs();

        update(owner, id, "Nettoyage", 30, 0).andExpect(status().isOk());
        assertLog(onlyLog(), "SERVICE_PRICE_CHANGED", "SERVICE", id, """
                {"oldPriceCents": null, "newPriceCents": 0, "serviceName": "Nettoyage"}""");
        forgetLogs();

        // A PUT replaces the whole service: without a price, it no longer has one.
        send(put(owner.path("/services/" + id)), owner.token(), "{\"name\": \"Nettoyage\", \"durationMinutes\": 30}")
                .andExpect(status().isOk());
        assertLog(onlyLog(), "SERVICE_PRICE_CHANGED", "SERVICE", id, """
                {"oldPriceCents": 0, "newPriceCents": null, "serviceName": "Nettoyage"}""");
    }

    @Test
    void recordsAnUpdateByStaffWithoutPriceChange() throws Exception {
        long id = createService("Nettoyage", 30, 10_000);
        Session staff = addStaff(owner, STAFF);
        forgetLogs();

        update(staff, id, "Détartrage", 45, 10_000).andExpect(status().isOk());

        JsonNode log = onlyLog();
        assertLog(log, "SERVICE_UPDATED", "SERVICE", id, """
                {"serviceName": "Détartrage", "oldName": "Nettoyage", "newName": "Détartrage",
                 "oldDurationMinutes": 30, "newDurationMinutes": 45}""");
        assertActor(log, STAFF, "STAFF");
        getAs(owner.token(), owner.path("/services")).andExpect(jsonPath("$[1].name").value("Détartrage"));
    }

    @Test
    void recordsNothingWhenAServiceDoesNotChange() throws Exception {
        long id = createService("Nettoyage", 30, 10_000);
        forgetLogs();

        update(owner, id, "  Nettoyage ", 30, 10_000).andExpect(status().isOk());

        assertThat(logs()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"durationMinutes\": 30}",
            "{\"name\": \" \", \"durationMinutes\": 30}",
            "{\"name\": \"A\"}",
            "{\"name\": \"A\", \"durationMinutes\": 0}",
            "{\"name\": \"A\", \"durationMinutes\": 1441}",
            "{\"name\": \"A\", \"durationMinutes\": 30, \"priceCents\": -1}",
            "{\"name\": \"A\", \"durationMinutes\": 30, \"priceCents\": 10000001}"})
    void refusesAnInvalidServiceUpdate(String body) throws Exception {
        send(put(owner.path("/services/" + owner.serviceId())), owner.token(), body)
                .andExpect(error(400, "VALIDATION_ERROR"));
        assertThat(logs()).isEmpty();
    }

    @Test
    void onlyUpdatesTheServicesOfTheClinic() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        update(owner, other.serviceId(), "Volé", 30, 1).andExpect(error(404, "SERVICE_NOT_FOUND"));
        update(owner, 999_999, "Volé", 30, 1).andExpect(error(404, "SERVICE_NOT_FOUND"));
        send(put(other.path("/services/" + other.serviceId())), owner.token(), serviceBody("Volé", 30, 1))
                .andExpect(error(403, "FORBIDDEN"));
        send(put(owner.path("/services/" + owner.serviceId())), null, serviceBody("Volé", 30, 1))
                .andExpect(error(401, "UNAUTHORIZED"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM services WHERE name = 'Volé'", Integer.class)).isZero();
        assertThat(countLogs()).isZero();
    }

    @Test
    void recordsTheCreationAndTheCancellationOfASlot() throws Exception {
        long id = createSlot();

        assertLog(onlyLog(), "SLOT_CREATED", "SLOT", id, """
                {"serviceId": %d, "startsAt": "2027-01-17T14:30:00Z", "practitionerName": "Dr. Tremblay"}
                """.formatted(owner.serviceId()));

        createdId(postAs(owner.token(), owner.path("/waitlist"), entryBody(owner.serviceId(), "Marie")));
        forgetLogs();
        postAs(owner.token(), owner.path("/slots/" + id + "/cancel"), null).andExpect(status().isOk());
        // Refused: no log.
        postAs(owner.token(), owner.path("/slots/" + id + "/cancel"), null).andExpect(error(409, "SLOT_NOT_BOOKED"));

        JsonNode log = onlyLog();
        assertLog(log, "SLOT_CANCELLED", "SLOT", id, "{\"offersCreated\": 1}");
        assertActor(log, OWNER, "OWNER");
    }

    /** The practitioner may come from the title of the event, where calendars often have the name of the patient. */
    @Test
    void recordsEachImportedSlotWithoutTheTitleOfItsEvent() throws Exception {
        String ics = "BEGIN:VCALENDAR\r\n"
                + "BEGIN:VEVENT\r\nSUMMARY:Marie 514-555-0100\r\nDTSTART:20270116T140000Z\r\n"
                + "DTEND:20270116T143000Z\r\nEND:VEVENT\r\n"
                + "BEGIN:VEVENT\r\nSUMMARY:Luc\r\nDTSTART:20270117T140000Z\r\nDTEND:20270117T143000Z\r\nEND:VEVENT\r\n"
                + "BEGIN:VEVENT\r\nSUMMARY:Passé\r\nDTSTART:20260117T140000Z\r\nDTEND:20260117T143000Z\r\n"
                + "END:VEVENT\r\nEND:VCALENDAR";
        String body = json.writeValueAsString(Map.of("serviceId", owner.serviceId(), "icsContent", ics));

        JsonNode slots = read(postAs(owner.token(), owner.path("/calendar/import-ics"), body)
                .andExpect(status().isOk())).get("slots");
        // Only duplicates: no log.
        postAs(owner.token(), owner.path("/calendar/import-ics"), body).andExpect(status().isOk());

        JsonNode logs = logs();
        assertThat(slots).hasSize(2);
        assertThat(logs).hasSize(2);
        assertLog(logs.get(1), "SLOT_CREATED", "SLOT", slots.get(0).get("id").asLong(), """
                {"source": "ICS_IMPORT", "serviceId": %d, "startsAt": "2027-01-16T14:00:00Z"}
                """.formatted(owner.serviceId()));
        assertLog(logs.get(0), "SLOT_CREATED", "SLOT", slots.get(1).get("id").asLong(), """
                {"source": "ICS_IMPORT", "serviceId": %d, "startsAt": "2027-01-17T14:00:00Z"}
                """.formatted(owner.serviceId()));
        assertNowhere("514-555-0100", "Marie");
    }

    @Test
    void recordsAnInvitationAndItsRevocationOnce() throws Exception {
        String token = invite(owner, STAFF);
        long id = invitationId();

        JsonNode invited = onlyLog();
        assertLog(invited, "STAFF_INVITED", "STAFF_INVITATION", id,
                "{\"invitedEmail\": \"" + STAFF + "\", \"role\": \"STAFF\"}");
        assertActor(invited, OWNER, "OWNER");
        forgetLogs();

        for (int i = 0; i < 2; i++) {
            send(delete(owner.path("/staff/invitations/" + id)), owner.token(), null)
                    .andExpect(status().isNoContent());
        }

        JsonNode revoked = onlyLog();
        assertLog(revoked, "STAFF_INVITATION_REVOKED", "STAFF_INVITATION", id,
                "{\"invitedEmail\": \"" + STAFF + "\"}");
        assertActor(revoked, OWNER, "OWNER");
        assertNowhere(token);
    }

    @Test
    void theNewMemberIsTheActorOfTheAcceptation() throws Exception {
        addStaff(owner, STAFF);

        JsonNode logs = logs();
        assertThat(logs).hasSize(2);
        assertLog(logs.get(0), "STAFF_INVITATION_ACCEPTED", "STAFF_INVITATION", invitationId(), null);
        assertActor(logs.get(0), STAFF, "STAFF");
        assertThat(logs.get(1).get("action").asText()).isEqualTo("STAFF_INVITED");
    }

    @Test
    void keepsTheLogsOfARemovedMember() throws Exception {
        Session staff = addStaff(owner, STAFF);
        long staffId = userId(STAFF);
        forgetLogs();
        postAs(staff.token(), staff.path("/services"), serviceBody("Suivi", 20, null)).andExpect(status().isCreated());
        assertActor(onlyLog(), STAFF, "STAFF");

        send(delete(owner.path("/staff/" + staffId)), owner.token(), null).andExpect(status().isNoContent());

        JsonNode logs = logs();
        assertThat(logs).hasSize(2);
        assertLog(logs.get(0), "STAFF_REMOVED", "USER", staffId,
                "{\"removedEmail\": \"" + STAFF + "\", \"removedRole\": \"STAFF\"}");
        assertActor(logs.get(0), OWNER, "OWNER");
        assertThat(logs.get(1).get("actorUserId").isNull()).isTrue();
        assertThat(logs.get(1).get("actorEmail").asText()).isEqualTo(STAFF);
        assertThat(logs.get(1).get("actorRole").asText()).isEqualTo("STAFF");
    }

    @Test
    void recordsTheRemovalOfAWaitlistEntryWithoutPatientData() throws Exception {
        long id = createdId(postAs(owner.token(), owner.path("/waitlist"), """
                {"serviceId": %d, "patientName": "Marie Lavoie", "patientEmail": "marie@example.com",
                 "patientPhone": "514-555-0100", "notifyChannel": "BOTH",
                 "smsConsentAttested": true, "emailConsentAttested": true}
                """.formatted(owner.serviceId())));
        forgetLogs();

        postAs(owner.token(), owner.path("/waitlist/" + id + "/cancel"), null).andExpect(status().isOk());
        postAs(owner.token(), owner.path("/waitlist/" + id + "/cancel"), null)
                .andExpect(error(409, "WAITLIST_ENTRY_INELIGIBLE"));

        JsonNode log = onlyLog();
        assertLog(log, "WAITLIST_ENTRY_DELETED", "WAITLIST_ENTRY", id,
                "{\"serviceId\": %d, \"previousStatus\": \"WAITING\"}".formatted(owner.serviceId()));
        assertActor(log, OWNER, "OWNER");
        assertNowhere("Marie", "marie@example.com", "514-555-0100", "5145550100");
    }

    @Test
    void theRoleOfTheActorComesFromTheDatabase() throws Exception {
        jdbc.update("UPDATE users SET role = 'STAFF' WHERE email = ?", OWNER);
        createService("Nettoyage", 30, null);
        jdbc.update("UPDATE users SET role = 'OWNER' WHERE email = ?", OWNER);

        assertActor(onlyLog(), OWNER, "STAFF");
    }

    @Test
    void neverRecordsASecret() throws Exception {
        String revoked = invite(owner, "autre@rosemont.ca");
        send(delete(owner.path("/staff/invitations/" + invitationId())), owner.token(), null)
                .andExpect(status().isNoContent());
        String accepted = invite(owner, STAFF);
        postAs(null, "/api/public/invitations/" + accepted + "/accept", passwordBody(PASSWORD))
                .andExpect(status().isCreated());
        String feed = read(getAs(owner.token(), owner.path("/calendar"))).get("token").asText();
        long slot = createSlot();
        long entry = createdId(postAs(owner.token(), owner.path("/waitlist"), """
                {"serviceId": %d, "patientName": "Marie", "patientPhone": "514-555-0100", "notifyChannel": "SMS",
                 "smsConsentAttested": true}
                """.formatted(owner.serviceId())));
        postAs(owner.token(), owner.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk());
        String offer = jdbc.queryForObject("SELECT token FROM slot_offers", String.class);
        String unsubscribe = jdbc.queryForObject("SELECT unsubscribe_token FROM waitlist_entries", String.class);
        postAs(owner.token(), owner.path("/waitlist/" + entry + "/cancel"), null).andExpect(status().isOk());
        send(delete(owner.path("/staff/" + userId(STAFF))), owner.token(), null).andExpect(status().isNoContent());

        assertThat(countLogs()).isEqualTo(9);
        assertThat(feed).hasSize(64);
        assertNowhere(revoked, accepted, "/invite/", "inviteUrl", PASSWORD, "$2a$", "password", feed, offer, unsubscribe,
                "514-555-0100", "5145550100", owner.token());
    }

    @Test
    void isRolledBackWithTheOperation() {
        transaction.executeWithoutResult(status -> {
            catalog.create(owner.clinicId(), new CreateServiceRequest("Nettoyage", 30, null));
            assertThat(countLogs()).isEqualTo(1);
            status.setRollbackOnly();
        });

        assertThat(countLogs()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM services", Integer.class)).isEqualTo(1);
    }

    @Test
    void hasNoActorOutsideARequest() throws Exception {
        catalog.create(owner.clinicId(), new CreateServiceRequest("Nettoyage", 30, null));

        JsonNode log = onlyLog();
        assertThat(log.get("actorUserId").isNull()).isTrue();
        assertThat(log.get("actorEmail").isNull()).isTrue();
        assertThat(log.get("actorRole").isNull()).isTrue();
    }

    private void assertLog(JsonNode log, String action, String entityType, long entityId, String metadata)
            throws Exception {
        assertThat(log.get("action").asText()).isEqualTo(action);
        assertThat(log.get("entityType").asText()).isEqualTo(entityType);
        assertThat(log.get("entityId").asLong()).isEqualTo(entityId);
        assertThat(log.get("metadata")).isEqualTo(json.readTree(metadata == null ? "null" : metadata));
    }

    private void assertActor(JsonNode log, String email, String role) {
        assertThat(log.get("actorUserId").asLong()).isEqualTo(userId(email));
        assertThat(log.get("actorEmail").asText()).isEqualTo(email);
        assertThat(log.get("actorRole").asText()).isEqualTo(role);
    }

    /** Neither in the stored metadata, nor in the response of the API. */
    private void assertNowhere(String... secrets) throws Exception {
        List<String> stored = jdbc.queryForList(
                "SELECT metadata_json FROM audit_logs WHERE metadata_json IS NOT NULL", String.class);
        String response = getAs(owner.token(), "/api/v1/audit-logs").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(stored).isNotEmpty().allSatisfy(metadata -> assertThat(metadata).doesNotContain(secrets));
        assertThat(response).doesNotContain(secrets);
    }

    private JsonNode logs() throws Exception {
        return read(getAs(owner.token(), "/api/v1/audit-logs").andExpect(status().isOk())).get("items");
    }

    private JsonNode onlyLog() throws Exception {
        JsonNode logs = logs();
        assertThat(logs).hasSize(1);
        return logs.get(0);
    }

    private int countLogs() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Integer.class);
    }

    private void forgetLogs() {
        jdbc.update("DELETE FROM audit_logs");
    }

    private long createSlot() throws Exception {
        return createdId(postAs(owner.token(), owner.path("/slots"),
                slotBody(owner.serviceId(), "2027-01-17T14:30:00Z", "2027-01-17T15:00:00Z")));
    }

    private long createService(String name, int durationMinutes, Integer priceCents) throws Exception {
        return createdId(postAs(
                owner.token(), owner.path("/services"), serviceBody(name, durationMinutes, priceCents)));
    }

    private ResultActions update(Session session, long id, String name, int durationMinutes, Integer priceCents)
            throws Exception {
        return send(put(session.path("/services/" + id)), session.token(),
                serviceBody(name, durationMinutes, priceCents));
    }

    private static String serviceBody(String name, int durationMinutes, Integer priceCents) {
        return "{\"name\": \"%s\", \"durationMinutes\": %d, \"priceCents\": %d}"
                .formatted(name, durationMinutes, priceCents);
    }

    private long invitationId() {
        return jdbc.queryForObject("SELECT MAX(id) FROM staff_invitations", Long.class);
    }

    private long userId(String email) {
        return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
    }
}
