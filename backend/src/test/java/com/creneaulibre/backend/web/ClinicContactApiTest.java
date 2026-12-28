package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;

/** PATCH /api/clinics/{clinicId}/contact, and where the address and the phone are then shown. */
class ClinicContactApiTest extends ApiTestSupport {

    private static final String ADDRESS = "12, rue Masson";
    private static final String PHONE = "514-555-0123";
    private static final String BOTH = "{\"address\": \"" + ADDRESS + "\", \"phone\": \"" + PHONE + "\"}";

    @Autowired
    private JdbcTemplate jdbc;

    private Session owner;

    @BeforeEach
    void registerClinic() throws Exception {
        owner = register("Clinique Rosemont", "admin@rosemont.ca");
    }

    @Test
    void theOwnerSetsTheContactInfoShownEverywhere() throws Exception {
        update("{\"address\": \"  " + ADDRESS + " \", \"phone\": \" " + PHONE + "  \"}")
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"clinicId": %d, "address": "%s", "phone": "%s"}
                        """.formatted(owner.clinicId(), ADDRESS, PHONE), JsonCompareMode.STRICT));

        for (String path : List.of("/api/auth/me", "/api/public/clinics/clinique-rosemont")) {
            getAs(owner.token(), path).andExpect(status().isOk())
                    .andExpect(jsonPath("$.address").value(ADDRESS))
                    .andExpect(jsonPath("$.phone").value(PHONE));
        }
    }

    @Test
    void anAbsentFieldIsLeftUnchanged() throws Exception {
        update(BOTH).andExpect(status().isOk());

        update("{\"phone\": \"450-555-0100\"}").andExpect(status().isOk());
        assertStored(ADDRESS, "450-555-0100");
        update("{\"address\": \"1, rue Neuve\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("450-555-0100"));
        assertStored("1, rue Neuve", "450-555-0100");
        update("{}").andExpect(status().isOk()).andExpect(jsonPath("$.address").value("1, rue Neuve"));
        assertStored("1, rue Neuve", "450-555-0100");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "\"\"", "\"   \""})
    void aNullOrBlankFieldIsCleared(String value) throws Exception {
        update(BOTH).andExpect(status().isOk());

        update("{\"address\": " + value + "}").andExpect(status().isOk())
                .andExpect(content().json("""
                        {"clinicId": %d, "address": null, "phone": "%s"}
                        """.formatted(owner.clinicId(), PHONE), JsonCompareMode.STRICT));
        assertStored(null, PHONE);
        update("{\"phone\": " + value + "}").andExpect(status().isOk());
        assertStored(null, null);
    }

    @Test
    void theLengthsAreCheckedOnceTrimmed() throws Exception {
        String address = "é".repeat(255);
        String phone = "5".repeat(40);

        update(body("  " + address + "  ", "  " + phone + "  ")).andExpect(status().isOk());

        assertStored(address, phone);
    }

    @ParameterizedTest
    @CsvSource({"256, 10", "10, 41"})
    void aValueThatIsTooLongIsRefusedAndNothingChanges(int addressLength, int phoneLength) throws Exception {
        update(BOTH).andExpect(status().isOk());
        jdbc.update("DELETE FROM audit_logs");

        update(body("a".repeat(addressLength), "5".repeat(phoneLength))).andExpect(error(400, "VALIDATION_ERROR"));

        assertStored(ADDRESS, PHONE);
        assertThat(logs()).isEmpty();
    }

    /** At the start and at the end too: such a character is refused, not trimmed. Alone, it does not clear the field. */
    @ParameterizedTest
    @ValueSource(ints = {0x00, 0x01, '\t', '\n', 0x0B, '\r', 0x1B, 0x1F, 0x7F, 0x80, 0x85, 0x9F})
    void aControlCharacterIsRefusedAndNothingChanges(int codePoint) throws Exception {
        update(BOTH).andExpect(status().isOk());
        jdbc.update("DELETE FROM audit_logs");
        String control = Character.toString(codePoint);

        for (String value : List.of(control + "123", "12" + control + "3", "123" + control, control,
                " " + control + " ")) {
            for (String field : List.of("address", "phone")) {
                update(json.writeValueAsString(Map.of(field, value))).andExpect(error(400, "VALIDATION_ERROR"));
            }
        }

        assertStored(ADDRESS, PHONE);
        assertThat(logs()).isEmpty();
    }

    @Test
    void aValidFieldIsNotStoredWhenTheOtherOneIsRefused() throws Exception {
        update(BOTH).andExpect(status().isOk());

        update(body("1, rue Neuve", "450-555-0100\\n")).andExpect(error(400, "VALIDATION_ERROR"));
        update(body("1, rue Neuve\\r\\n", "450-555-0100")).andExpect(error(400, "VALIDATION_ERROR"));

        assertStored(ADDRESS, PHONE);
    }

    @Test
    void accentsAndPunctuationAreAccepted() throws Exception {
        String address = "12-A, rue de l'Église (3e étage) #4 / Bât. C + à côté; Forêt-Façade, Noël: «où» & \"Œuvre\"";
        String phone = "+1 (514) 555-0123, #45 / p.6";

        update(json.writeValueAsString(Map.of("address", address, "phone", phone))).andExpect(status().isOk())
                .andExpect(jsonPath("$.address").value(address))
                .andExpect(jsonPath("$.phone").value(phone));

        assertStored(address, phone);
    }

    @Test
    void onlyTheOwnerOfTheClinicIsAllowed() throws Exception {
        Session staff = addStaff(owner, "reception@rosemont.ca");
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        send(patch(owner.path("/contact")), staff.token(), BOTH).andExpect(error(403, "FORBIDDEN"));
        send(patch(owner.path("/contact")), other.token(), BOTH).andExpect(error(403, "FORBIDDEN"));
        send(patch(owner.path("/contact")), null, BOTH).andExpect(error(401, "UNAUTHORIZED"));

        assertStored(null, null);
    }

    @Test
    void doesNotTouchTheOtherClinics() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        update(BOTH).andExpect(status().isOk());

        getAs(other.token(), "/api/auth/me").andExpect(jsonPath("$.address").isEmpty())
                .andExpect(jsonPath("$.phone").isEmpty());
    }

    @Test
    void theAuditLogOnlySaysWhatChanged() throws Exception {
        update(BOTH).andExpect(status().isOk());
        update("{\"address\": \"" + ADDRESS + "\", \"phone\": null}").andExpect(status().isOk());

        JsonNode logs = logs();
        assertThat(logs).hasSize(2).allSatisfy(log -> {
            assertThat(log.get("action").asText()).isEqualTo("CLINIC_CONTACT_UPDATED");
            assertThat(log.get("entityType").asText()).isEqualTo("CLINIC");
            assertThat(log.get("entityId").asLong()).isEqualTo(owner.clinicId());
            assertThat(log.get("actorEmail").asText()).isEqualTo("admin@rosemont.ca");
        });
        assertThat(logs.get(1).get("metadata")).isEqualTo(json.readTree("""
                {"addressSet": true, "phoneSet": true, "fieldsChanged": ["address", "phone"]}"""));
        assertThat(logs.get(0).get("metadata")).isEqualTo(json.readTree("""
                {"addressSet": true, "phoneSet": false, "fieldsChanged": ["phone"]}"""));
        assertThat(jdbc.queryForList("SELECT metadata_json FROM audit_logs", String.class)).hasSize(2)
                .allSatisfy(metadata -> assertThat(metadata).doesNotContain(PHONE, ADDRESS, "Masson", "555"));
    }

    /** Same rule as for the services. */
    @Test
    void nothingIsRecordedWhenNothingChanges() throws Exception {
        update(BOTH).andExpect(status().isOk());
        jdbc.update("DELETE FROM audit_logs");

        update(BOTH).andExpect(status().isOk());
        update("{}").andExpect(status().isOk());

        assertThat(logs()).isEmpty();
    }

    private ResultActions update(String body) throws Exception {
        return send(patch(owner.path("/contact")), owner.token(), body);
    }

    private static String body(String address, String phone) {
        return "{\"address\": \"" + address + "\", \"phone\": \"" + phone + "\"}";
    }

    private void assertStored(String address, String phone) {
        Map<String, Object> clinic = jdbc.queryForMap(
                "SELECT address, phone FROM clinics WHERE id = ?", owner.clinicId());
        assertThat(clinic).containsEntry("address", address).containsEntry("phone", phone);
    }

    private JsonNode logs() throws Exception {
        return read(getAs(owner.token(), "/api/v1/audit-logs").andExpect(status().isOk())).get("items");
    }
}
