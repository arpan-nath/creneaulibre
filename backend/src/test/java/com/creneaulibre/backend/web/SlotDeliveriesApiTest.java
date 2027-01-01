package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.notification.DeliveryResult;
import com.creneaulibre.backend.notification.NotificationSender;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

class SlotDeliveriesApiTest extends ApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private NotificationSender notificationSender;

    @AfterEach
    void resetMocks() {
        reset(notificationSender);
    }

    @Test
    void returnsSummaryMappedStatusesAndMaskedContactsForClinicSlot() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        addPatient(clinic, "Alice Martin", "+15145551234", null, "SMS");
        addPatient(clinic, "Bruno Gagnon", "+15145552345", null, "SMS");
        addPatient(clinic, "Claire Roy", "+15145553456", null, "SMS");
        addPatient(clinic, "David Tremblay", "+15145554567", null, "SMS");
        addPatient(clinic, "Eva Lavoie", "+15145555678", null, "SMS");
        addPatient(clinic, "Félix Bouchard", null, "felix@clinique.ca", "EMAIL");

        long slotId = bookedSlot(clinic);
        doReturn(DeliveryResult.sent("SM0001")).when(notificationSender).send(any());
        // Wait: unique constraint on provider_message_id means each row needs a distinct SID or null.
        // Return null SID from default stub, then set explicit statuses in DB to test every mapping cleanly.
        doReturn(DeliveryResult.sent()).when(notificationSender).send(any());
        postAs(clinic.token(), clinic.path("/slots/" + slotId + "/cancel"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offersSent").value(6));

        // Wait for async dispatch threads to finish so subsequent SQL updates are deterministic
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            Integer pending = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM notification_outbox WHERE status = 'PENDING'", Integer.class);
            if (pending != null && pending == 0) break;
            Thread.sleep(20);
        }

        // Update each outbox row by patient name to cover all status mappings:
        // Alice (SMS): SENT + DELIVERED -> DELIVERED
        jdbc.update("""
                UPDATE notification_outbox o SET status = 'SENT', delivery_status = 'DELIVERED',
                    delivered_at = '2027-01-15 12:00:05.000000'
                WHERE offer_id = (SELECT so.id FROM slot_offers so JOIN waitlist_entries w ON w.id = so.waitlist_entry_id
                    WHERE so.slot_id = ? AND w.patient_name = 'Alice Martin')""", slotId);
        // Bruno (SMS): SENT + UNDELIVERED + error 30003 -> FAILED with errorCode 30003
        jdbc.update("""
                UPDATE notification_outbox o SET status = 'SENT', delivery_status = 'UNDELIVERED',
                    delivery_error_code = '30003'
                WHERE offer_id = (SELECT so.id FROM slot_offers so JOIN waitlist_entries w ON w.id = so.waitlist_entry_id
                    WHERE so.slot_id = ? AND w.patient_name = 'Bruno Gagnon')""", slotId);
        // Claire (SMS): PENDING (queued/retrying) -> PENDING
        jdbc.update("""
                UPDATE notification_outbox o SET status = 'PENDING', delivery_status = NULL
                WHERE offer_id = (SELECT so.id FROM slot_offers so JOIN waitlist_entries w ON w.id = so.waitlist_entry_id
                    WHERE so.slot_id = ? AND w.patient_name = 'Claire Roy')""", slotId);
        // David (SMS): CANCELLED -> CANCELLED (excluded from summary buckets)
        jdbc.update("""
                UPDATE notification_outbox o SET status = 'CANCELLED', delivery_status = NULL
                WHERE offer_id = (SELECT so.id FROM slot_offers so JOIN waitlist_entries w ON w.id = so.waitlist_entry_id
                    WHERE so.slot_id = ? AND w.patient_name = 'David Tremblay')""", slotId);
        // Eva (SMS): SENT + ACCEPTED -> SENT
        jdbc.update("""
                UPDATE notification_outbox o SET status = 'SENT', delivery_status = 'ACCEPTED'
                WHERE offer_id = (SELECT so.id FROM slot_offers so JOIN waitlist_entries w ON w.id = so.waitlist_entry_id
                    WHERE so.slot_id = ? AND w.patient_name = 'Eva Lavoie')""", slotId);
        // Félix (EMAIL): even if delivery_status were DELIVERED, EMAIL never exceeds SENT
        jdbc.update("""
                UPDATE notification_outbox o SET status = 'SENT', delivery_status = 'DELIVERED'
                WHERE offer_id = (SELECT so.id FROM slot_offers so JOIN waitlist_entries w ON w.id = so.waitlist_entry_id
                    WHERE so.slot_id = ? AND w.patient_name = 'Félix Bouchard')""", slotId);

        String body = getAs(clinic.token(), "/api/slots/" + slotId + "/deliveries")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.pending").value(1))
                .andExpect(jsonPath("$.summary.sent").value(2))
                .andExpect(jsonPath("$.summary.delivered").value(1))
                .andExpect(jsonPath("$.summary.failed").value(1))
                .andExpect(jsonPath("$.items.length()").value(6))
                .andReturn().getResponse().getContentAsString();

        // Full phone numbers and full email must NEVER appear in the response
        assertThat(body).doesNotContain("5145551234", "5145552345", "felix@clinique.ca");

        JsonNode items = json.readTree(body).get("items");
        Map<String, JsonNode> byName = new java.util.HashMap<>();
        items.forEach(item -> byName.put(item.get("recipient").get("displayName").asText(), item));

        // Every item id must be a numeric outbox id, unique per slot, and stable across consecutive reads
        java.util.List<Long> firstReadIds = new java.util.ArrayList<>();
        items.forEach(item -> {
            assertThat(item.get("id").isIntegralNumber()).isTrue();
            firstReadIds.add(item.get("id").longValue());
        });
        assertThat(firstReadIds).hasSize(6).doesNotHaveDuplicates();

        String secondBody = getAs(clinic.token(), "/api/slots/" + slotId + "/deliveries")
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        java.util.List<Long> secondReadIds = new java.util.ArrayList<>();
        json.readTree(secondBody).get("items").forEach(item -> secondReadIds.add(item.get("id").longValue()));
        assertThat(secondReadIds).containsExactlyElementsOf(firstReadIds);

        assertThat(byName.get("Alice Martin").get("status").asText()).isEqualTo("DELIVERED");
        assertThat(byName.get("Alice Martin").get("channel").asText()).isEqualTo("SMS");
        assertThat(byName.get("Alice Martin").get("recipient").get("maskedContact").asText()).isEqualTo("\u2022\u2022\u2022-\u2022\u2022\u2022-1234");
        assertThat(byName.get("Alice Martin").has("errorCode")).isFalse();

        assertThat(byName.get("Bruno Gagnon").get("status").asText()).isEqualTo("FAILED");
        assertThat(byName.get("Bruno Gagnon").get("errorCode").asText()).isEqualTo("30003");
        assertThat(byName.get("Bruno Gagnon").get("recipient").get("maskedContact").asText()).isEqualTo("\u2022\u2022\u2022-\u2022\u2022\u2022-2345");

        assertThat(byName.get("Claire Roy").get("status").asText()).isEqualTo("PENDING");
        assertThat(byName.get("David Tremblay").get("status").asText()).isEqualTo("CANCELLED");
        assertThat(byName.get("David Tremblay").has("errorCode")).isFalse();
        assertThat(byName.get("Eva Lavoie").get("status").asText()).isEqualTo("SENT");

        assertThat(byName.get("Félix Bouchard").get("channel").asText()).isEqualTo("EMAIL");
        assertThat(byName.get("Félix Bouchard").get("status").asText()).isEqualTo("SENT");
        assertThat(byName.get("Félix Bouchard").get("recipient").get("maskedContact").asText()).isEqualTo("f\u2022\u2022\u2022@clinique.ca");
    }

    @Test
    void crossClinicSlotReturns404AndUnauthenticatedReturns401() throws Exception {
        Session clinicA = register("Clinique A", "a@clinic.ca");
        Session clinicB = register("Clinique B", "b@clinic.ca");
        long slotA = bookedSlot(clinicA);

        // Rule 3: another clinic's slot and an unknown slot return the exact same 404 status and body
        var foreign = getAs(clinicB.token(), "/api/slots/" + slotA + "/deliveries")
                .andExpect(error(404, "NOT_FOUND"))
                .andReturn().getResponse();
        var unknown = getAs(clinicB.token(), "/api/slots/999999/deliveries")
                .andExpect(error(404, "NOT_FOUND"))
                .andReturn().getResponse();
        assertThat(foreign.getContentAsString()).isEqualTo(unknown.getContentAsString());
        // m4: the headers too, so that nothing tells the two cases apart.
        assertThat(headersOf(foreign)).isEqualTo(headersOf(unknown));

        // Unauthenticated request returns 401
        getAs(null, "/api/slots/" + slotA + "/deliveries")
                .andExpect(error(401, "UNAUTHORIZED"));

        // Staff of the same clinic can read deliveries
        Session staffA = addStaff(clinicA, "staff@clinic.ca");
        getAs(staffA.token(), "/api/slots/" + slotA + "/deliveries")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.pending").value(0))
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    private static Map<String, List<String>> headersOf(org.springframework.mock.web.MockHttpServletResponse response) {
        Map<String, List<String>> headers = new java.util.TreeMap<>();
        for (String name : response.getHeaderNames()) {
            headers.put(name.toLowerCase(java.util.Locale.ROOT), response.getHeaders(name).stream().sorted().toList());
        }
        return headers;
    }

    /** m3: one errorCode format, the numeric carrier code; absent when the failure has no carrier code. */
    @Test
    void errorCodeIsTheNumericCarrierCodeOrAbsent() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        addPatient(clinic, "Bruno Gagnon", "+15145552345", null, "SMS");
        addPatient(clinic, "Chloe Roy", "+15145553456", null, "SMS");
        long slotId = bookedSlot(clinic);
        doReturn(DeliveryResult.sent()).when(notificationSender).send(any());
        postAs(clinic.token(), clinic.path("/slots/" + slotId + "/cancel"), null).andExpect(status().isOk());
        waitUntilSent();
        jdbc.update("""
                UPDATE notification_outbox o SET status = 'SENT', delivery_status = 'UNDELIVERED',
                    delivery_error_code = '30003'
                WHERE offer_id = (SELECT so.id FROM slot_offers so JOIN waitlist_entries w ON w.id = so.waitlist_entry_id
                    WHERE so.slot_id = ? AND w.patient_name = 'Bruno Gagnon')""", slotId);
        // Failed before Twilio accepted it: only an application code, which is not exposed.
        jdbc.update("""
                UPDATE notification_outbox o SET status = 'FAILED', delivery_status = NULL,
                    last_error_code = 'TWILIO_CONNECTION_FAILED'
                WHERE offer_id = (SELECT so.id FROM slot_offers so JOIN waitlist_entries w ON w.id = so.waitlist_entry_id
                    WHERE so.slot_id = ? AND w.patient_name = 'Chloe Roy')""", slotId);

        String body = getAs(clinic.token(), "/api/slots/" + slotId + "/deliveries")
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Map<String, JsonNode> byName = new java.util.HashMap<>();
        json.readTree(body).get("items").forEach(item -> byName.put(item.get("recipient").get("displayName").asText(), item));
        assertThat(byName.get("Bruno Gagnon").get("status").asText()).isEqualTo("FAILED");
        assertThat(byName.get("Bruno Gagnon").get("errorCode").asText()).isEqualTo("30003");
        assertThat(byName.get("Chloe Roy").get("status").asText()).isEqualTo("FAILED");
        assertThat(byName.get("Chloe Roy").hasNonNull("errorCode")).isFalse();
        assertThat(body).doesNotContain("TWILIO_");
    }

    /** m5: a local part of one character is not shown. */
    @Test
    void masksAnEmailWhoseLocalPartHasOneCharacter() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        addPatient(clinic, "Zoe", null, "z@clinique.ca", "EMAIL");
        long slotId = bookedSlot(clinic);
        doReturn(DeliveryResult.sent()).when(notificationSender).send(any());
        postAs(clinic.token(), clinic.path("/slots/" + slotId + "/cancel"), null).andExpect(status().isOk());
        waitUntilSent();

        String body = getAs(clinic.token(), "/api/slots/" + slotId + "/deliveries")
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(body).get("items").get(0).get("recipient").get("maskedContact").asText())
                .isEqualTo("\u2022\u2022\u2022@clinique.ca");
    }

    private void waitUntilSent() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            Integer pending = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM notification_outbox WHERE status = 'PENDING'", Integer.class);
            if (pending != null && pending == 0) {
                return;
            }
            Thread.sleep(20);
        }
    }

    private void addPatient(Session clinic, String name, String phone, String email, String channel) throws Exception {
        Map<String, Object> payload = new java.util.HashMap<>();
        payload.put("serviceId", clinic.serviceId());
        payload.put("patientName", name);
        if (phone != null) payload.put("patientPhone", phone);
        if (email != null) payload.put("patientEmail", email);
        payload.put("notifyChannel", channel);
        if ("SMS".equals(channel)) payload.put("smsConsentAttested", true);
        if ("EMAIL".equals(channel)) payload.put("emailConsentAttested", true);
        postAs(clinic.token(), clinic.path("/waitlist"), json.writeValueAsString(payload))
                .andExpect(status().isCreated());
    }

    private long bookedSlot(Session clinic) throws Exception {
        return createdId(postAs(clinic.token(), clinic.path("/slots"), json.writeValueAsString(Map.of(
                "serviceId", clinic.serviceId(),
                "startsAt", "2027-01-15T14:30:00Z",
                "endsAt", "2027-01-15T15:00:00Z",
                "practitionerName", "Dr. Tremblay"))));
    }
}
