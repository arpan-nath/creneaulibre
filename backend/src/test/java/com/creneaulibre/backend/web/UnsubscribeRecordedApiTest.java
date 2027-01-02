package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.ChannelConsentStatus;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.notification.ConsentGatedNotificationSender;
import com.creneaulibre.backend.notification.DeliveryResult;
import com.creneaulibre.backend.notification.NotificationSender;
import com.creneaulibre.backend.notification.OfferNotification;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.notification.OpsAlertService;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 202 UNSUBSCRIBE_RECORDED_PENDING promises two things to the patient: the unsubscription is recorded, and no email of this
 * clinic leaves any more. Each test removes one of them, or checks the promise on what reaches the provider.
 */
@ExtendWith(OutputCaptureExtension.class)
class UnsubscribeRecordedApiTest extends ApiTestSupport {

    private static final String EMAIL = "marie@example.com";

    private static final List<OfferNotification> SENT = new CopyOnWriteArrayList<>();

    @TestBean
    private NotificationSender sender;

    static NotificationSender sender() {
        return notification -> {
            SENT.add(notification);
            return DeliveryResult.sent();
        };
    }

    @MockitoSpyBean
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private ContactOptOuts optOuts;

    @MockitoSpyBean
    private OpsAlertService alerts;

    @Autowired
    private ConsentGatedNotificationSender gate;

    private Session rosemont;
    private long marie;
    private long elsewhere;
    private String path;

    /** Marie waits in two clinics, with the same email. */
    @BeforeEach
    void patients() throws Exception {
        SENT.clear();
        rosemont = register("Clinique Rosemont", "admin@rosemont.ca");
        marie = add(rosemont);
        elsewhere = add(register("Clinique Laurier", "admin@laurier.ca"));
        path = "/api/public/unsubscribe/" + jdbc.queryForObject(
                "SELECT unsubscribe_token FROM waitlist_entries WHERE id = ?", String.class, marie);
    }

    /** The promise itself: from the answer on, and as long as the unsubscription waits, no email reaches the provider. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void whileTheUnsubscriptionWaitsNoEmailOfTheClinicLeaves(boolean withClinic) throws Exception {
        assertThat(email(marie)).as("before").isEqualTo(DeliveryResult.sent());
        SENT.clear();
        receiveUnknown(withClinic ? rosemont.clinicId() : null);

        assertRecorded(postAs(null, path, null));
        assertThat(pendingUnsubscriptions()).isEqualTo(1);
        for (int run = 0; run < 2; run++) {
            assertThat(email(marie).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
            assertRecorded(getAs(null, path));
            applyOptOuts();
        }
        assertThat(SENT).isEmpty();
        // Recorded, but not done.
        assertThat(unsubscribed()).isZero();
        assertThat(pendingUnsubscriptions()).isEqualTo(1);

        // The other clinic only waits for an unknown request that could be about it.
        assertThat(email(elsewhere).outcome())
                .isEqualTo(withClinic ? DeliveryResult.Outcome.SENT : DeliveryResult.Outcome.REFUSED);

        // The unsubscription itself blocks the emails too, without the unknown request: the promise outlives it.
        SENT.clear();
        jdbc.update("DELETE FROM inbound_opt_outs WHERE type = 'MYSTERY'");
        assertThat(email(marie)).isEqualTo(DeliveryResult.refused("OPTED_OUT"));
        applyOptOuts();
        assertThat(email(marie)).isEqualTo(DeliveryResult.refused("OPTED_OUT"));
        assertThat(SENT).isEmpty();
        assertDone(getAs(null, path));
        assertDone(postAs(null, path, null));
    }

    /** The one-click of the mail software (RFC 8058) and a second click of the patient get the same answer. */
    @Test
    void repeatingTheRequestGivesTheSameAnswer() throws Exception {
        receiveUnknown(rosemont.clinicId());

        assertRecorded(postAs(null, path, null));
        assertRecorded(postAs(null, path, "{}"));
        assertRecorded(mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).content("List-Unsubscribe=One-Click")));
    }

    /** The emails are refused, but the patient asked for nothing: the page still shows the form. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anUnknownRequestAloneIsNeverSaidToBeRecorded(boolean withClinic) throws Exception {
        receiveUnknown(withClinic ? rosemont.clinicId() : null);

        assertThat(email(marie).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        assertAnswer(getAs(null, path), false);
        assertThat(pendingUnsubscriptions()).as("read-only").isZero();
    }

    /** Recorded, but the gate would let an email leave: the promise would be false. */
    @Test
    void nothingIsPromisedIfTheEmailsAreNotRefused() throws Exception {
        receiveUnknown(rosemont.clinicId());
        doReturn(ChannelConsentStatus.OK).when(optOuts).pendingStatus(ContactChannel.EMAIL, rosemont.clinicId(), EMAIL);

        assertBusy(postAs(null, path, null));
        assertThat(pendingUnsubscriptions()).isEqualTo(1);
        assertBusy(getAs(null, path));
    }

    /** The database refuses the INSERT. Even behind an unknown request, which already blocks the emails. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anUnsubscriptionThatIsNotRecordedIsBusy(boolean behindAnUnknownOne, CapturedOutput output) throws Exception {
        if (behindAnUnknownOne) {
            receiveUnknown(rosemont.clinicId());
        }
        doThrow(new UncategorizedSQLException("x", "x", new SQLException("disk full"))).when(jdbc)
                .update(contains("INSERT INTO inbound_opt_outs (type, contact_key, clinic_id, entry_id, received_at)\nVALUES"),
                        any(Object[].class));

        assertBusy(postAs(null, path, null));

        assertThat(pendingUnsubscriptions()).isZero();
        assertThat(logs(output)).contains("UNSUBSCRIBE_NOT_RECORDED").doesNotContain(EMAIL);
        verify(alerts).recordFailure(Channel.EMAIL, "UNSUBSCRIBE_NOT_RECORDED");
        // Nor does the page say so afterwards.
        assertAnswer(getAs(null, path), false);
    }

    /** It is recorded, but nothing confirms what became of it: no promise, and no alert about a lost unsubscription. */
    @Test
    void aFailureToReadTheInboxIsBusy(CapturedOutput output) throws Exception {
        receiveUnknown(rosemont.clinicId());
        doThrow(poolTimeout()).when(jdbc)
                .query(contains("FROM inbound_opt_outs WHERE contact_key"), any(RowMapper.class), any(Object[].class));

        assertBusy(getAs(null, path));
        doThrow(new UncategorizedSQLException("x", "x", new SQLException("x"))).when(jdbc)
                .query(contains("FROM inbound_opt_outs WHERE contact_key"), any(RowMapper.class), any(Object[].class));
        assertBusy(postAs(null, path, null));

        assertThat(pendingUnsubscriptions()).isEqualTo(1);
        assertNotReportedAsLost(output);
    }

    /** Only the last check fails: whether the emails are refused. */
    @Test
    void aFailureToCheckThatTheEmailsAreRefusedIsBusy(CapturedOutput output) throws Exception {
        receiveUnknown(rosemont.clinicId());
        doThrow(new UncategorizedSQLException("x", "x", new SQLException("x")))
                .when(optOuts).pendingStatus(ContactChannel.EMAIL, rosemont.clinicId(), EMAIL);
        assertBusy(postAs(null, path, null));

        doThrow(poolTimeout()).when(optOuts).pendingStatus(ContactChannel.EMAIL, rosemont.clinicId(), EMAIL);
        assertBusy(getAs(null, path));

        assertThat(pendingUnsubscriptions()).isEqualTo(1);
        assertNotReportedAsLost(output);
    }

    /** Applied already: done, whatever still waits for the same email. */
    @Test
    void whatIsAppliedIsDoneEvenBehindAnUnknownRequest() throws Exception {
        receiveUnknown(rosemont.clinicId());
        assertRecorded(postAs(null, path, null));
        jdbc.update("UPDATE waitlist_entries SET email_unsubscribed_at = '2027-01-01 00:00:00' WHERE id = ?", marie);

        assertDone(getAs(null, path));
        assertDone(postAs(null, path, null));
    }

    private void assertNotReportedAsLost(CapturedOutput output) {
        assertThat(logs(output)).contains("Service occupé").doesNotContain("UNSUBSCRIBE_NOT_RECORDED", EMAIL);
        verify(alerts, never()).recordFailure(Channel.EMAIL, "UNSUBSCRIBE_NOT_RECORDED");
    }

    /** Of the application only: MockMvc prints the requests of a test that failed, maybe in the output of the next one. */
    private static String logs(CapturedOutput output) {
        return output.getOut().lines().filter(line -> line.contains("[creneaulibre-backend]"))
                .collect(Collectors.joining("\n"));
    }

    /** The approved text, to the letter, and nothing about the patient. Nothing to repeat either. */
    private static void assertRecorded(ResultActions result) throws Exception {
        result.andExpect(status().isAccepted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist(HttpHeaders.RETRY_AFTER))
                .andExpect(content().json("""
                        {"code": "UNSUBSCRIBE_RECORDED_PENDING",
                         "message": "Votre demande est enregistrée. Vous ne recevrez plus de courriels de cette clinique."}
                        """, JsonCompareMode.STRICT));
    }

    private static void assertDone(ResultActions result) throws Exception {
        assertAnswer(result, true);
    }

    private static void assertAnswer(ResultActions result, boolean unsubscribed) throws Exception {
        result.andExpect(status().isOk()).andExpect(content().json("""
                {"clinicName": "Clinique Rosemont", "emailUnsubscribed": %s}
                """.formatted(unsubscribed), JsonCompareMode.STRICT));
    }

    private static void assertBusy(ResultActions result) throws Exception {
        result.andExpect(error(503, "SERVICE_BUSY")).andExpect(header().string(HttpHeaders.RETRY_AFTER, "2"));
    }

    private static RuntimeException poolTimeout() {
        return new CannotGetJdbcConnectionException("x", new SQLTransientConnectionException(
                "HikariPool-1 - Connection is not available, request timed out after 3000ms"));
    }

    /** Through the gate, the only way to the providers. */
    private DeliveryResult email(long entryId) {
        return gate.send(new OfferNotification(Channel.EMAIL, EMAIL, "http://localhost:3000/claim/abc", "Marie",
                "Clinique", "Nettoyage", NOW.plusSeconds(3600), NOW.plusSeconds(1800), entryId,
                "http://localhost:3000/unsubscribe/def", "http://localhost:8080/api/public/unsubscribe/def"),
                Optional::empty);
    }

    private void receiveUnknown(Long clinicId) {
        jdbc.update("INSERT INTO inbound_opt_outs (type, contact_key, clinic_id, received_at) "
                + "VALUES ('MYSTERY', ?, ?, '2026-01-01 00:00:00')", EMAIL, clinicId);
    }

    private int pendingUnsubscriptions() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM inbound_opt_outs WHERE type = 'UNSUBSCRIBE' "
                + "AND processed_at IS NULL", Integer.class);
    }

    private int unsubscribed() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM waitlist_entries WHERE email_unsubscribed_at IS NOT NULL", Integer.class);
    }

    private long add(Session clinic) throws Exception {
        return createdId(postAs(clinic.token(), clinic.path("/waitlist"), """
                {"serviceId": %d, "patientName": "Marie", "patientEmail": "%s", "notifyChannel": "EMAIL",
                 "emailConsentAttested": true}
                """.formatted(clinic.serviceId(), EMAIL)));
    }
}
