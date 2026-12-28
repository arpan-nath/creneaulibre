package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.repository.ClinicRepository;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;

/** Appointment downloaded by the patient once the slot is claimed. */
class OfferCalendarApiTest extends ApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ClinicRepository clinics;

    @Test
    void theClaimedAppointmentCanBeDownloaded() throws Exception {
        SlotOffer offer = data.pendingOffer(data.slot(SlotStatus.OPEN), "Marie Gagnon");
        postAs(null, "/api/public/offers/" + offer.getToken() + "/claim", null).andExpect(status().isOk());

        String ics = download(offer);

        assertThat(ics.split("\r\n")).containsExactly(
                "BEGIN:VCALENDAR",
                "VERSION:2.0",
                "PRODID:-//CreneauLibre//Calendar//EN",
                "CALSCALE:GREGORIAN",
                "BEGIN:VEVENT",
                "UID:offer-" + offer.getId() + "@creneaulibre",
                "DTSTAMP:20270115T120000Z",
                "DTSTART:20270115T143000Z",
                "DTEND:20270115T150000Z",
                "SUMMARY:Nettoyage dentaire — Clinique Rosemont",
                "DESCRIPTION:Service : Nettoyage dentaire\\nClinique : Clinique Rosemont\\nPra",
                " ticien : Dr. Tremblay",
                "END:VEVENT",
                "END:VCALENDAR");
        assertThat(ics).endsWith("END:VCALENDAR\r\n").doesNotContain("Marie", "Gagnon", "patient@example.com");
    }

    @Test
    void textIsEscapedAndLongLinesAreFolded() throws Exception {
        SlotOffer offer = claimedOffer();
        jdbc.update("UPDATE services SET name = ?", "Examen, suivi; A\\B\n" + "é".repeat(60));
        jdbc.update("UPDATE clinics SET name = ?", "Clinique 🦷 " + "ç".repeat(60));
        jdbc.update("UPDATE slots SET practitioner_name = ?", "Dre. Côté, MD;\r\nBureau \\2");

        String ics = download(offer);

        assertThat(ics.replace("\r\n", "")).doesNotContain("\r", "\n");
        assertThat(ics.split("\r\n")).allSatisfy(line ->
                assertThat(line.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75));
        String service = "Examen\\, suivi\\; A\\\\B\\n" + "é".repeat(60);
        String clinic = "Clinique 🦷 " + "ç".repeat(60);
        assertThat(unfold(ics)).contains(
                "SUMMARY:" + service + " — " + clinic,
                "DESCRIPTION:Service : " + service + "\\nClinique : " + clinic
                        + "\\nPraticien : Dre. Côté\\, MD\\;\\nBureau \\\\2");
    }

    @Test
    void theAddressOfTheClinicIsTheEscapedLocation() throws Exception {
        SlotOffer offer = claimedOffer();
        jdbc.update("UPDATE clinics SET address = ?", "12, rue Masson; bureau 3\nMontréal \\ QC");

        String ics = download(offer);

        assertThat(ics).containsOnlyOnce("LOCATION");
        List<String> lines = unfold(ics);
        assertThat(lines).contains("LOCATION:12\\, rue Masson\\; bureau 3\\nMontréal \\\\ QC");
        assertThat(lines.indexOf("BEGIN:VEVENT")).isLessThan(indexOfLocation(lines));
        assertThat(lines.indexOf("END:VEVENT")).isGreaterThan(indexOfLocation(lines));
    }

    /** Stored without the validation of the API, which refuses line breaks: the calendar must be safe on its own. */
    @Test
    void anAddressCannotInjectALine() throws Exception {
        SlotOffer offer = claimedOffer();
        Clinic clinic = clinics.findById(offer.getSlot().getClinic().getId()).orElseThrow();
        String address = "12 rue Masson\r\nATTENDEE:mailto:evil@example.com";
        clinic.updateContact(address, null);
        clinics.saveAndFlush(clinic);
        assertThat(jdbc.queryForObject("SELECT address FROM clinics WHERE id = ?", String.class, clinic.getId()))
                .isEqualTo(address);

        String ics = download(offer);

        assertThat(ics.replace("\r\n", "")).doesNotContain("\r", "\n");
        assertThat(ics.split("\r\n")).noneMatch(line -> line.startsWith("ATTENDEE"));
        assertThat(unfold(ics)).noneMatch(line -> line.startsWith("ATTENDEE"))
                .contains("LOCATION:12 rue Masson\\nATTENDEE:mailto:evil@example.com");
    }

    @Test
    void aLongLocationIsFolded() throws Exception {
        SlotOffer offer = claimedOffer();
        String address = "é".repeat(255);
        jdbc.update("UPDATE clinics SET address = ?", address);

        String ics = download(offer);

        assertThat(ics.split("\r\n")).allSatisfy(line ->
                assertThat(line.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75));
        assertThat(unfold(ics)).contains("LOCATION:" + address);
    }

    /** The last one only has a control character, which cannot be written. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", "\n", "\u0001"})
    void thereIsNoLocationWithoutAnAddress(String address) throws Exception {
        SlotOffer offer = claimedOffer();
        jdbc.update("UPDATE clinics SET address = ?", address);

        assertThat(download(offer)).doesNotContain("LOCATION");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void aBlankPractitionerIsLeftOut(String practitioner) throws Exception {
        SlotOffer offer = claimedOffer();
        jdbc.update("UPDATE slots SET practitioner_name = ?", practitioner);

        assertThat(unfold(download(offer)))
                .contains("DESCRIPTION:Service : Nettoyage dentaire\\nClinique : Clinique Rosemont");
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/calendar", "application/json", "text/html", "image/png"})
    void noAcceptHeaderIsRefused(String accept) throws Exception {
        String claimed = path(claimedOffer().getToken());

        mockMvc.perform(get(claimed).accept(accept)).andExpect(status().isOk());
        mockMvc.perform(get(path(TestData.newToken())).accept(accept)).andExpect(error(404, "NOT_FOUND"));
    }

    @Test
    void anUnknownTokenIsNotFound() throws Exception {
        getAs(null, path(TestData.newToken()))
                .andExpect(error(404, "NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Offre introuvable."));
    }

    @ParameterizedTest
    @CsvSource({
            "OPEN,    PENDING,     60",
            "OPEN,    PENDING,    -60",
            "OPEN,    EXPIRED,    -60",
            "CLAIMED, SUPERSEDED,  60"})
    void anOfferThatIsNotClaimedIsAConflict(SlotStatus slotStatus, OfferStatus offerStatus, long expiresIn)
            throws Exception {
        SlotOffer offer = data.offer(data.slot(slotStatus), "Marie", offerStatus, NOW.plusSeconds(expiresIn));

        getAs(null, path(offer.getToken()))
                .andExpect(error(409, "OFFER_NOT_CLAIMED"))
                .andExpect(jsonPath("$.message").value(
                        "Le rendez-vous n'est disponible qu'une fois le créneau réclamé avec cette offre."));
    }

    private SlotOffer claimedOffer() {
        return data.offer(data.slot(SlotStatus.CLAIMED), "Marie", OfferStatus.CLAIMED, NOW.plusSeconds(60));
    }

    private static String path(String token) {
        return "/api/public/offers/" + token + "/calendar.ics";
    }

    private static int indexOfLocation(List<String> lines) {
        return IntStream.range(0, lines.size()).filter(i -> lines.get(i).startsWith("LOCATION:")).findFirst()
                .orElseThrow();
    }

    private static List<String> unfold(String ics) {
        return List.of(ics.replace("\r\n ", "").split("\r\n"));
    }

    private String download(SlotOffer offer) throws Exception {
        MockHttpServletResponse response = getAs(null, path(offer.getToken()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"creneaulibre-rdv.ics\""))
                .andReturn().getResponse();
        assertThat(response.getContentType()).isEqualToIgnoringCase("text/calendar;charset=utf-8");
        assertThat(MediaType.parseMediaType(response.getContentType()))
                .isEqualTo(MediaType.parseMediaType("text/calendar; charset=utf-8"));
        return new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
