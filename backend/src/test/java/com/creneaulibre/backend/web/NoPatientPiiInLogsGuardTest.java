package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.creneaulibre.backend.config.FatalErrorShutdown;
import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.consent.InboundOptOut.Type;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.domain.UserRole;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.notification.ConsentGatedNotificationSender;
import com.creneaulibre.backend.notification.DeliveryResult;
import com.creneaulibre.backend.notification.NotificationDispatcher;
import com.creneaulibre.backend.notification.NotificationOutbox;
import com.creneaulibre.backend.notification.NotificationRetryJob;
import com.creneaulibre.backend.notification.NotificationSender;
import com.creneaulibre.backend.notification.OfferNotification;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.notification.OpsAlertService;
import com.creneaulibre.backend.notification.OptOutInboxJob;
import com.creneaulibre.backend.notification.TwilioSignatures;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.UserRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.security.AdminProperties;
import com.creneaulibre.backend.service.DemoClinicCleanupService;
import com.creneaulibre.backend.service.OfferExpirationService;
import com.creneaulibre.backend.service.SlotClaimService;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.hibernate.engine.jdbc.spi.SqlExceptionHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Guard: no name, phone, email, offer token or unsubscribe token of a patient in the technical logs, over the whole life
 * of an offer, the consent and the opt-outs (Twilio webhook, email unsubscribe), including when they fail. The sender is
 * the real one of the test profile; those of Twilio, Resend and the webhook, including their failures, are covered by
 * NativeProvidersTest and NotificationSenderTest.
 */
@TestPropertySource(properties = "app.notifications.twilio.auth-token=" + NoPatientPiiInLogsGuardTest.TWILIO_TOKEN)
class NoPatientPiiInLogsGuardTest extends ApiTestSupport {

    /** Alone, it only opens the inbound webhook: without the other variables, Twilio is not used for sending. */
    static final String TWILIO_TOKEN = "guard-twilio-secret";

    private static final String TWILIO_WEBHOOK = "/api/webhooks/twilio/sms";

    private static final String APPLICATION = "com.creneaulibre";

    /**
     * Set to TRACE one by one, which bypasses the levels of logback-spring.xml: only FrameworkLogLevelFloorFilter then
     * keeps the bound SQL values, the bodies and the URLs of the requests out of the logs.
     */
    private static final List<String> FRAMEWORKS = List.of("org.hibernate", "org.hibernate.SQL",
            "org.hibernate.orm.jdbc.bind", "org.hibernate.orm.jdbc.extract", "org.springframework",
            "org.springframework.jdbc.core", "org.springframework.web", "_org.springframework", "org.apache");

    private static final Patient SMS_PATIENT =
            new Patient("Zephira", "Quintelon", "514-555-0199", "zephira.quintelon@example.test", "SMS");
    private static final Patient EMAIL_PATIENT =
            new Patient("Oswaldine", "Brixtervane", "(514) 555-0188", "oswaldine.brixtervane@example.test", "EMAIL");
    /** Added by the clinic rather than by the patient. */
    private static final Patient CLINIC_PATIENT =
            new Patient("Thaddeusz", "Vorlanque", "514 555 0177", "thaddeusz.vorlanque@example.test", "BOTH");

    private record Patient(String firstName, String lastName, String phone, String email, String channel) {

        String name() {
            return firstName + " " + lastName;
        }

        /** Digits only; the E.164 form contains them. */
        String digits() {
            return phone.replaceAll("\\D", "");
        }

        List<String> secrets() {
            return List.of(firstName, lastName, phone, digits(), "+1" + digits(), email);
        }
    }

    /** Synchronous, so that the notifications are logged before the end of the request. */
    @TestBean(name = "notificationExecutor")
    private TaskExecutor executor;

    static TaskExecutor executor() {
        return new SyncTaskExecutor();
    }

    /** The real service, except in the tests that make it fail. */
    @MockitoSpyBean
    private SlotClaimService claims;

    /** Same. */
    @MockitoSpyBean
    private ContactOptOuts optOuts;

    /** Same. */
    @MockitoSpyBean
    private InboundOptOuts inbox;

    /** Same. */
    @MockitoSpyBean
    private OptOutInboxJob optOutJob;

    /** Same as in production, except that the JVM does not end (RecordingExit). */
    @MockitoSpyBean
    private FatalErrorShutdown fatalErrors;

    /** The provider, behind the consent gate. */
    @MockitoSpyBean
    private NotificationSender sender;

    @Autowired
    private ConsentGatedNotificationSender gate;

    @MockitoSpyBean
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private OfferExpirationService expiration;

    @MockitoSpyBean
    private DemoClinicCleanupService demoCleanup;

    @MockitoSpyBean
    private NotificationRetryJob retries;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private ClinicRepository clinics;

    @Autowired
    private ServiceRepository services;

    @Autowired
    private UserRepository users;

    @Autowired
    private WaitlistEntryRepository entries;

    @Autowired
    private SlotRepository slots;

    @Autowired
    private Clock clock;

    @Autowired
    private PlatformTransactionManager transactions;

    @Test
    void theLifeOfAnOfferLogsNoPatientData() throws Exception {
        List<String> secrets = new ArrayList<>();
        for (Patient patient : List.of(SMS_PATIENT, EMAIL_PATIENT, CLINIC_PATIENT)) {
            secrets.addAll(patient.secrets());
        }

        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            String slug = jdbc.queryForObject("SELECT slug FROM clinics", String.class);
            String signup = "/api/public/clinics/" + slug + "/waitlist";
            for (Patient patient : List.of(SMS_PATIENT, EMAIL_PATIENT)) {
                postAs(null, signup, body(clinic, patient)).andExpect(status().isCreated());
                postAs(null, signup, body(clinic, patient)).andExpect(error(409, "WAITLIST_ALREADY_JOINED"));
            }
            // Refused values end up in the message of the exception.
            postAs(null, signup, body(clinic, SMS_PATIENT).replace("\"SMS\"", "\"" + SMS_PATIENT.name() + "\""))
                    .andExpect(error(400, "MALFORMED_REQUEST"));
            postAs(null, signup, body(clinic, EMAIL_PATIENT).replace("@example.test", "@"))
                    .andExpect(error(400, "INVALID_CONTACT"));
            postAs(null, signup, body(clinic, EMAIL_PATIENT).replace("\"consent\": true", "\"consent\": false"))
                    .andExpect(error(400, "VALIDATION_ERROR"));
            postAs(clinic.token(), clinic.path("/waitlist"), body(clinic, CLINIC_PATIENT).replace("true", "false"))
                    .andExpect(error(400, "CONSENT_REQUIRED"));
            long added = createdId(postAs(clinic.token(), clinic.path("/waitlist"), body(clinic, CLINIC_PATIENT)));

            long slot = bookedSlot(clinic);
            postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.offersSent").value(3));
            secrets.addAll(tokens());
            String winner = tokenOf(SMS_PATIENT);
            getAs(null, "/api/public/offers/" + winner).andExpect(status().isOk());
            String appointment = "/api/public/offers/" + winner + "/calendar.ics";
            getAs(null, appointment).andExpect(error(409, "OFFER_NOT_CLAIMED"));
            postAs(null, "/api/public/offers/" + winner + "/claim", null).andExpect(status().isOk());
            getAs(null, appointment).andExpect(status().isOk());
            postAs(null, "/api/public/offers/" + tokenOf(EMAIL_PATIENT) + "/claim", null)
                    .andExpect(error(409, "SLOT_ALREADY_CLAIMED"));

            postAs(clinic.token(), clinic.path("/waitlist/" + added + "/cancel"), null).andExpect(status().isOk());

            // A second slot, whose offer expires before a new wave.
            long second = bookedSlot(clinic);
            postAs(clinic.token(), clinic.path("/slots/" + second + "/cancel"), null)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.offersSent").value(1));
            jdbc.update("UPDATE slot_offers SET expires_at = '2027-01-15 12:00:00' WHERE slot_id = ?", second);
            postAs(null, signup, body(clinic, SMS_PATIENT)).andExpect(status().isCreated());
            expiration.expireDue();
            assertThat(tokens()).hasSize(5);
            secrets.addAll(tokens());
            assertThat(unsubscribeTokens()).hasSize(4);
            secrets.addAll(unsubscribeTokens());
        });

        // The logs were captured, including those of the notifications and of the job.
        assertThat(logs).anyMatch(log -> log.contains("Notification SMS"))
                .anyMatch(log -> log.contains("Notification EMAIL")).anyMatch(log -> log.contains("Expiration"));
        assertNoneIn(logs, secrets);
    }

    @Test
    void aDemoLogsNoPatientData() throws Exception {
        List<String> secrets = new ArrayList<>(SMS_PATIENT.secrets());

        List<String> logs = capture(() -> {
            Session demo = demo();
            for (Map<String, Object> patient : jdbc.queryForList(
                    "SELECT patient_name, patient_email, patient_phone FROM waitlist_entries")) {
                patient.values().stream().filter(value -> value != null).map(Object::toString).forEach(secrets::add);
            }
            // The eight seeded patients, with at least a name and an email.
            assertThat(secrets).hasSizeGreaterThanOrEqualTo(SMS_PATIENT.secrets().size() + 16);
            createdId(postAs(demo.token(), demo.path("/waitlist"), body(demo, SMS_PATIENT)));
            postAs(demo.token(), demo.path("/slots/" + bookedSlot(demo) + "/cancel"), null)
                    .andExpect(status().isOk());
            postAs(null, "/api/public/offers/" + tokenOf(SMS_PATIENT) + "/claim", null).andExpect(status().isOk());
            secrets.addAll(tokens());
            secrets.addAll(unsubscribeTokens());
        });

        assertThat(logs).anyMatch(log -> log.contains("Demo clinic"));
        assertNoneIn(logs, secrets);
    }

    /** A calendar exported from another tool names the patients of the clinic. */
    @Test
    void theImportOfACalendarLogsNoPatientData() throws Exception {
        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            String times = "DTSTART:20270116T140000Z\r\nDTEND:20270116T143000Z\r\n";
            // With and without a practitioner: the summary, here the name of a patient, then becomes the practitioner.
            importIcs(clinic, "Dr. Roy", event(times, SMS_PATIENT)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.importedCount").value(1));
            importIcs(clinic, null, event(times, EMAIL_PATIENT)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.slots[0].practitionerName").value(EMAIL_PATIENT.name()));
            // Skipped, then refused.
            importIcs(clinic, "Dr. Roy", event("DTSTART:" + CLINIC_PATIENT.name() + "\r\n", CLINIC_PATIENT))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.importedCount").value(0));
            postAs(clinic.token(), clinic.path("/calendar/import-ics"), json.writeValueAsString(Map.of(
                    "serviceId", clinic.serviceId(), "icsContent", details(CLINIC_PATIENT))))
                    .andExpect(error(400, "VALIDATION_ERROR"));
        });

        // The request itself is only logged by Spring at DEBUG, which the framework loggers never reach (logback-spring.xml).
        assertThat(logs).isNotEmpty();
        assertNoneIn(logs, allSecrets());
    }

    /** The replies forwarded by Twilio, the links of the emails, and what they block afterwards. */
    @Test
    void theOptOutsLogNoPatientData() throws Exception {
        List<String> secrets = new ArrayList<>(allSecrets());
        String text = "Bonjour, ici " + SMS_PATIENT.name();
        Patient stranger = new Patient("Ximenora", "Falkenrath", "514-555-0166", "ximenora@example.test", "SMS");
        secrets.addAll(stranger.secrets());
        secrets.addAll(List.of("Bonjour, ici", TWILIO_TOKEN));

        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            Session other = register("Clinique Laurier", "admin@laurier.ca");
            long sms = add(clinic, SMS_PATIENT);
            long email = add(clinic, EMAIL_PATIENT);
            long elsewhere = add(other, SMS_PATIENT);
            // Otherwise no SMS leaves, and the STOP answers no clinic.
            doReturn(DeliveryResult.sent()).when(sender).send(any());
            postAs(clinic.token(), clinic.path("/slots/" + bookedSlot(clinic) + "/cancel"), null)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.offersSent").value(2));
            secrets.addAll(tokens());
            secrets.addAll(unsubscribeTokens());

            // Refused, ignored, then applied; twice, as Twilio may do.
            mockMvc.perform(reply(SMS_PATIENT.phone(), "STOP")).andExpect(error(403, "INVALID_SIGNATURE"));
            mockMvc.perform(reply(SMS_PATIENT.phone(), "STOP").header("X-Twilio-Signature", SMS_PATIENT.email()))
                    .andExpect(error(403, "INVALID_SIGNATURE"));
            receive(SMS_PATIENT.phone(), text).andExpect(status().isOk());
            receive(SMS_PATIENT.name(), "STOP").andExpect(status().isOk());
            receive(stranger.phone(), "STOP").andExpect(status().isOk());
            for (String keyword : List.of("STOP", "STOP", "START", "START", "ARRET")) {
                receive(SMS_PATIENT.phone(), keyword).andExpect(status().isOk());
            }
            attest(clinic, sms, "SMS").andExpect(error(409, "CHANNEL_OPTED_OUT"));
            attest(other, elsewhere, "SMS").andExpect(error(409, "CHANNEL_UNAVAILABLE"));
            attest(clinic, email, "EMAIL").andExpect(status().isOk());

            String link = "/api/public/unsubscribe/" + unsubscribeTokenOf(email);
            getAs(null, link).andExpect(status().isOk());
            // From mail software, then from the page.
            mockMvc.perform(post(link).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .content("List-Unsubscribe=One-Click")).andExpect(status().isOk());
            postAs(null, link, null).andExpect(jsonPath("$.emailUnsubscribed").value(true));
            // A damaged link.
            for (String wrong : List.of(EMAIL_PATIENT.email(), unsubscribeTokenOf(email) + "x")) {
                getAs(null, "/api/public/unsubscribe/" + wrong).andExpect(error(404, "NOT_FOUND"));
                postAs(null, "/api/public/unsubscribe/" + wrong, null).andExpect(error(404, "NOT_FOUND"));
            }

            // Shown, then blocked, before it is applied.
            getAs(null, link).andExpect(jsonPath("$.emailUnsubscribed").value(true));
            gate.send(message(Channel.EMAIL, email, EMAIL_PATIENT), Optional::empty);
            applyOptOuts();

            // Messages that were already queued.
            gate.send(message(Channel.SMS, sms, SMS_PATIENT), Optional::empty);
            gate.send(message(Channel.EMAIL, email, EMAIL_PATIENT), Optional::empty);
        });

        assertThat(logs).anyMatch(log -> log.contains("SMS opt-out received"))
                .anyMatch(log -> log.contains("SMS opt-in received"))
                .anyMatch(log -> log.contains("Email unsubscription received"))
                .anyMatch(log -> log.contains("Message not sent") && log.contains("channel SMS"))
                .anyMatch(log -> log.contains("Message not sent") && log.contains("channel EMAIL"));
        assertNoneIn(logs, secrets);
    }

    /** The webhook, the unsubscribe link and the consent gate, when the database refuses and quotes the values. */
    @Test
    void theFailuresOfTheOptOutsLogNoPatientData() throws Exception {
        List<String> secrets = new ArrayList<>(allSecrets());
        secrets.add(TWILIO_TOKEN);

        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            add(clinic, SMS_PATIENT);
            long email = add(clinic, EMAIL_PATIENT);
            long slot = bookedSlot(clinic);
            long second = bookedSlot(clinic);
            secrets.addAll(unsubscribeTokens());
            String token = unsubscribeTokenOf(email);

            doThrow(new IllegalStateException(quoting(SMS_PATIENT, token), cause(SMS_PATIENT)))
                    .when(inbox).recordSms(eq(Type.STOP), anyString(), any());
            receive(SMS_PATIENT.phone(), "STOP").andExpect(error(500, "INTERNAL_ERROR"));
            doThrow(new DataIntegrityViolationException(quoting(SMS_PATIENT, token), cause(SMS_PATIENT)))
                    .when(inbox).recordSms(eq(Type.START), anyString(), any());
            receive(SMS_PATIENT.phone(), "START").andExpect(error(409, "CONFLICT"));
            doThrow(new IllegalStateException(quoting(EMAIL_PATIENT, token), cause(EMAIL_PATIENT)))
                    .when(inbox).recordUnsubscription(any(), any(), anyString(), any());
            postAs(null, "/api/public/unsubscribe/" + token, null).andExpect(error(500, "INTERNAL_ERROR"));

            // The SMS fails after the check of the consent, then both channels fail during it.
            doThrow(new IllegalStateException(quoting(SMS_PATIENT, token), cause(SMS_PATIENT)))
                    .when(optOuts).recordSmsDispatch(any());
            postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk());
            secrets.addAll(tokens());
            jdbc.update("DELETE FROM slot_offers");
            jdbc.update("UPDATE waitlist_entries SET status = 'WAITING'");
            doThrow(new IllegalStateException(quoting(EMAIL_PATIENT, token), cause(EMAIL_PATIENT)))
                    .when(optOuts).isOptedOut(any(), any(), anyString());
            postAs(clinic.token(), clinic.path("/slots/" + second + "/cancel"), null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.offersSent").value(2));
            secrets.addAll(tokens());
        });

        // Each failure was logged, by the code under test.
        for (String logger : List.of("TwilioWebhookService", "PublicUnsubscribeService")) {
            assertThat(logs).anySatisfy(log -> assertThat(log)
                    .contains(GlobalExceptionHandler.class.getName(), logger, "\tat ", "Caused by: "));
        }
        assertThat(logs).anyMatch(log -> log.contains("dispatch could not be recorded"));
        // And alerted: StopUnderSaturationTest.
        assertThat(logs).anyMatch(log -> log.contains("STOP_NOT_RECORDED IllegalStateException"));
        assertThat(logs).anyMatch(log -> log.contains("UNSUBSCRIBE_NOT_RECORDED IllegalStateException"));
        for (String channel : List.of("SMS", "EMAIL")) {
            assertThat(logs).anySatisfy(log -> assertThat(log)
                    .contains("Échec d'envoi " + channel, "ConsentGatedNotificationSender", "\tat ", "Caused by: "));
        }
        assertNoneIn(logs, secrets);
    }

    /** The SMS was refused, and the database fails as well: the refusal is still what is stored. */
    @Test
    void aFailedUndoOfAnSmsDispatchLogsNoPatientData() throws Exception {
        List<String> secrets = new ArrayList<>(allSecrets());

        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            String token = unsubscribeTokenOf(add(clinic, SMS_PATIENT));
            long slot = bookedSlot(clinic);
            doReturn(DeliveryResult.permanent("TWILIO_21211")).when(sender).send(any());
            doThrow(new IllegalStateException(quoting(SMS_PATIENT, token), cause(SMS_PATIENT)))
                    .when(optOuts).undoSmsDispatch(anyLong());
            postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk());
            secrets.addAll(tokens());
            secrets.addAll(unsubscribeTokens());
        });

        assertThat(jdbc.queryForObject("SELECT last_error_code FROM notification_outbox", String.class))
                .isEqualTo("TWILIO_21211");
        assertThat(logs).anyMatch(log -> log.contains("dispatch could not be undone"));
        assertNoneIn(logs, secrets);
    }

    /** The webhook of Twilio (STOP, START) and the unsubscribe link: answered, then the application shuts down. */
    @Test
    void anErrorInTheOptOutRequestsShutsDownWithoutPatientData() throws Exception {
        List<String> secrets = new ArrayList<>(allSecrets());
        secrets.add(TWILIO_TOKEN);
        List<Error> errors = new ArrayList<>();

        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            add(clinic, SMS_PATIENT);
            String token = unsubscribeTokenOf(add(clinic, EMAIL_PATIENT));
            secrets.addAll(unsubscribeTokens());
            for (Patient patient : List.of(SMS_PATIENT, SMS_PATIENT, EMAIL_PATIENT)) {
                errors.add(new LinkageError(quoting(patient, token), cause(patient)));
            }

            doThrow(errors.get(0)).when(inbox).recordSms(eq(Type.STOP), anyString(), any());
            receive(SMS_PATIENT.phone(), "STOP").andExpect(error(500, "INTERNAL_ERROR"));
            doThrow(errors.get(1)).when(inbox).recordSms(eq(Type.START), anyString(), any());
            receive(SMS_PATIENT.phone(), "START").andExpect(error(500, "INTERNAL_ERROR"));
            doThrow(errors.get(2)).when(inbox).recordUnsubscription(any(), any(), anyString(), any());
            postAs(null, "/api/public/unsubscribe/" + token, null).andExpect(error(500, "INTERNAL_ERROR"));
        });

        assertShutDown(logs, errors, "TwilioWebhookService", "TwilioWebhookService", "PublicUnsubscribeService");
        assertNoneIn(logs, secrets);
    }

    /** While the gate reads the consent, then while it records the dispatch of the SMS: nothing is sent. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void anErrorInTheConsentGateShutsDownWithoutPatientData(boolean consentRead) throws Exception {
        List<String> secrets = new ArrayList<>(allSecrets());
        List<Error> errors = new ArrayList<>();

        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            String token = unsubscribeTokenOf(add(clinic, SMS_PATIENT));
            long slot = bookedSlot(clinic);
            errors.add(new LinkageError(quoting(SMS_PATIENT, token), cause(SMS_PATIENT)));
            if (consentRead) {
                doThrow(errors.get(0)).when(optOuts).recordSmsDispatch(any());
            } else {
                doThrow(errors.get(0)).when(optOuts).isOptedOut(any(), any(), anyString());
            }
            postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk());
            secrets.addAll(tokens());
            secrets.addAll(unsubscribeTokens());
        });

        verify(sender, never()).send(any());
        assertThat(logs).noneMatch(log -> log.contains("Échec d'envoi") || log.contains("could not be recorded"));
        assertShutDown(logs, errors, "ConsentGatedNotificationSender");
        assertNoneIn(logs, secrets);
    }

    /** @param origins for each error, in order, the class that let it through */
    private void assertShutDown(List<String> logs, List<Error> errors, String... origins) {
        errors.forEach(error -> verify(fatalErrors).shutDown(anyString(), same(error)));
        List<String> shutdowns = logs.stream().filter(log -> log.contains("the application shuts down")).toList();
        assertThat(shutdowns).hasSameSizeAs(errors).hasSize(origins.length);
        for (int i = 0; i < origins.length; i++) {
            assertThat(shutdowns.get(i)).contains(LinkageError.class.getName(), origins[i], "\tat ", "Caused by: ");
        }
    }

    @Test
    void anUnexpectedErrorLogsNoPatientData() throws Exception {
        aFailedClaimLogsNoPatientData(500, "INTERNAL_ERROR", "Erreur inattendue", IllegalStateException::new);
    }

    @Test
    void aDataConflictLogsNoPatientData() throws Exception {
        aFailedClaimLogsNoPatientData(409, "CONFLICT", "Conflit d'accès aux données",
                DataIntegrityViolationException::new);
    }

    /** A real request, filters and GlobalExceptionHandler included; only the exception of the service is provoked. */
    private void aFailedClaimLogsNoPatientData(int httpStatus, String code, String logged,
            BiFunction<String, Throwable, RuntimeException> exception) throws Exception {
        List<String> secrets = new ArrayList<>(SMS_PATIENT.secrets());

        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            createdId(postAs(clinic.token(), clinic.path("/waitlist"), body(clinic, SMS_PATIENT)));
            postAs(clinic.token(), clinic.path("/slots/" + bookedSlot(clinic) + "/cancel"), null)
                    .andExpect(status().isOk());
            String token = tokenOf(SMS_PATIENT);
            secrets.add(token);
            secrets.addAll(unsubscribeTokens());
            // As a driver does when it quotes the refused values.
            doThrow(exception.apply("Claim failed for " + SMS_PATIENT.name() + ", offer " + token,
                    new IllegalArgumentException("Duplicate entry '" + SMS_PATIENT.phone() + "'",
                            new IllegalArgumentException("Refused value: " + SMS_PATIENT.email()))))
                    .when(claims).claim(anyString());
            postAs(null, "/api/public/offers/" + token + "/claim", null).andExpect(error(httpStatus, code));
        });

        // The exception was logged, with its stack trace and its causes.
        assertThat(logs).anySatisfy(log -> assertThat(log)
                .contains(GlobalExceptionHandler.class.getName(), logged, "\tat ", "SlotClaimService", "Caused by: "));
        assertNoneIn(logs, secrets);
    }

    /** The scheduled cleanup, without any request: GlobalExceptionHandler is not involved. */
    @Test
    void aFailedDemoCleanupLogsNoPatientData() throws Exception {
        List<String> logs = capture(() -> {
            Session demo = demo();
            createdId(postAs(demo.token(), demo.path("/waitlist"), body(demo, SMS_PATIENT)));
            jdbc.update("UPDATE clinics SET created_at = '2027-01-14 11:59:59' WHERE id = ?", demo.clinicId());
            doThrow(quoting(SMS_PATIENT))
                    .when(jdbc).update(startsWith("DELETE FROM waitlist_entries WHERE clinic_id"), eq(demo.clinicId()));

            assertThat(demoCleanup.purgeExpired()).isZero();
        });

        assertLoggedWithoutMessages(logs, DemoClinicCleanupService.class.getName(), "could not be purged");
        assertNoneIn(logs, SMS_PATIENT.secrets());
    }

    /** The query that lists the demos, before any of them is purged. */
    @Test
    void aFailedSearchOfTheDemosToCleanLogsNoPatientData() throws Exception {
        ClinicRepository failing = mock(ClinicRepository.class);
        doThrow(quoting(SMS_PATIENT)).when(failing).findDemoIdsCreatedBefore(any(Instant.class));
        DemoClinicCleanupService cleanup = new DemoClinicCleanupService(failing, slots, jdbc, clock, transactions);

        List<String> logs = capture(() -> assertThat(cleanup.purgeExpired()).isZero());

        assertLoggedWithoutMessages(logs, DemoClinicCleanupService.class.getName(), "could not be listed");
        assertNoneIn(logs, SMS_PATIENT.secrets());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aFailedExpirationTaskLogsNoPatientData(boolean virtualThreads) throws Exception {
        aFailedScheduledTaskLogsNoPatientData("app.expiration", virtualThreads, () -> {
            doThrow(quoting(SMS_PATIENT)).when(expiration).expireDue();
            return () -> verify(expiration, timeout(10_000).atLeast(2)).expireDue();
        });
    }

    /** What the service does not catch itself. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aFailedDemoCleanupTaskLogsNoPatientData(boolean virtualThreads) throws Exception {
        aFailedScheduledTaskLogsNoPatientData("app.demo-cleanup", virtualThreads, () -> {
            doThrow(quoting(SMS_PATIENT)).when(demoCleanup).purgeExpired();
            return () -> verify(demoCleanup, timeout(10_000).atLeast(2)).purgeExpired();
        });
    }

    /** The query that lists the messages to retry; what happens next is covered by theRetriesLogNoPatientData. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aFailedRetryTaskLogsNoPatientData(boolean virtualThreads) throws Exception {
        aFailedScheduledTaskLogsNoPatientData("app.notification.retry", virtualThreads, () -> {
            doThrow(quoting(SMS_PATIENT)).when(retries).dispatchDue();
            return () -> verify(retries, timeout(10_000).atLeast(2)).dispatchDue();
        });
    }

    /** The query that lists the opt-outs; for what happens next, see aRequestThatCannotBeAppliedLogsNoPatientData. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aFailedOptOutTaskLogsNoPatientData(boolean virtualThreads) throws Exception {
        aFailedScheduledTaskLogsNoPatientData("app.opt-out-inbox", virtualThreads, () -> {
            doThrow(quoting(SMS_PATIENT)).when(optOutJob).applyDue();
            return () -> verify(optOutJob, timeout(10_000).atLeast(2)).applyDue();
        });
    }

    /** The phone and the email are in the inbox, and in the exceptions of what applies them. */
    @Test
    void aRequestThatCannotBeAppliedLogsNoPatientData() throws Exception {
        List<String> secrets = new ArrayList<>(allSecrets());

        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            add(clinic, SMS_PATIENT);
            String token = unsubscribeTokenOf(add(clinic, EMAIL_PATIENT));
            secrets.addAll(unsubscribeTokens());
            doThrow(new IllegalStateException(quoting(SMS_PATIENT, token), cause(SMS_PATIENT)))
                    .when(optOuts).tryApply(any());
            receive(SMS_PATIENT.phone(), "STOP").andExpect(status().isOk());
            postAs(null, "/api/public/unsubscribe/" + token, null).andExpect(status().isOk());
            applyOptOuts();
        });

        assertThat(jdbc.queryForList("SELECT contact_key FROM inbound_opt_outs ORDER BY id", String.class))
                .containsExactly("+1" + SMS_PATIENT.digits(), EMAIL_PATIENT.email());
        assertThat(logs).anyMatch(log -> log.contains("OPT_OUT_NOT_APPLIED") && log.contains("type=STOP"))
                .anyMatch(log -> log.contains("OPT_OUT_NOT_APPLIED") && log.contains("type=UNSUBSCRIBE"));
        assertNoneIn(logs, secrets);
    }

    private interface FailingTask {
        /** @return waits for the second run: the failure of the first one is then logged, and did not stop the task */
        Runnable prepare();
    }

    /**
     * Really scheduled, by the configuration of the application and the scheduler of Spring Boot. Scheduling is disabled
     * in the context of the tests: it is started in a child of this context, which uses its beans. Spring Boot has
     * another scheduler for virtual threads.
     */
    private void aFailedScheduledTaskLogsNoPatientData(String properties, boolean virtualThreads, FailingTask task)
            throws Exception {
        String configs = "com.creneaulibre.backend.config.";
        ApplicationContextRunner scheduling = new ApplicationContextRunner()
                .withParent(context)
                .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
                // Not visible from here; the one whose property is not enabled is ignored.
                .withUserConfiguration(Class.forName(configs + "ExpirationSchedulingConfig"),
                        Class.forName(configs + "DemoCleanupSchedulingConfig"),
                        Class.forName(configs + "NotificationRetrySchedulingConfig"),
                        Class.forName(configs + "OptOutInboxSchedulingConfig"))
                // Only the one of this test, whatever the default.
                .withPropertyValues("app.expiration.enabled=false", "app.demo-cleanup.enabled=false",
                        "app.notification.retry.enabled=false", "app.opt-out-inbox.enabled=false",
                        "app.opt-out-inbox.purge-interval=1h")
                .withPropertyValues(properties + ".enabled=true", properties + ".interval=20ms",
                        properties + ".poll-interval=20ms",
                        "spring.threads.virtual.enabled=" + virtualThreads);
        Runnable secondRun = task.prepare();

        List<String> logs = capture(() -> scheduling.run(started -> {
            assertThat(started).hasNotFailed();
            secondRun.run();
        }));

        assertLoggedWithoutMessages(logs, "ERROR", "scheduled task");
        assertNoneIn(logs, SMS_PATIENT.secrets());
    }

    /**
     * H2 and MySQL both quote the value refused by a unique constraint. Whatever the level of the logger of Hibernate,
     * since LOGGING_LEVEL_* variables can change it; null: inherited.
     */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"TRACE", "DEBUG", "INFO", "WARN", "ERROR"})
    void aRefusedDuplicateLogsNoPatientData(String level) throws Exception {
        // The whole identity of the patient in the only column whose value is unique.
        String value = "%s %s %s".formatted(SMS_PATIENT.name(), SMS_PATIENT.phone(), SMS_PATIENT.email());

        SQLException error = aRefusedValueLogsNoPatientData(level, clinic -> {
            users.saveAndFlush(new User(clinic, value, "hash", UserRole.STAFF));
            return () -> users.saveAndFlush(new User(clinic, value, "hash", UserRole.STAFF));
        });

        // Otherwise there would be nothing to hide.
        assertThat(leaks(List.of(error.getMessage()), SMS_PATIENT.secrets())).contains(
                SMS_PATIENT.firstName(), SMS_PATIENT.lastName(), SMS_PATIENT.phone(), SMS_PATIENT.email());
    }

    /** On the table of the patients. H2 quotes the value, MySQL only names the column. */
    @Test
    void aValueTooLongLogsNoPatientData() throws Exception {
        String phone = SMS_PATIENT.phone() + " " + SMS_PATIENT.name() + " " + SMS_PATIENT.email();
        assertThat(phone).hasSizeGreaterThan(32);

        aRefusedValueLogsNoPatientData(null, clinic -> {
            var service = services.save(new com.creneaulibre.backend.domain.Service(clinic, "Nettoyage", 30));
            return () -> entries.saveAndFlush(new WaitlistEntry(clinic, service, SMS_PATIENT.name(),
                    SMS_PATIENT.email(), phone, NotifyChannel.SMS, clock.instant(), "guard-unsubscribe-token"));
        });
    }

    private interface RefusedInsert {
        /** @return the insertion that the database refuses */
        Runnable prepare(Clinic clinic);
    }

    /** @return the real error of the database */
    private SQLException aRefusedValueLogsNoPatientData(String level, RefusedInsert insert) throws Exception {
        Logger hibernate = (Logger) LoggerFactory.getLogger(SqlExceptionHelper.class);
        Level initialLevel = hibernate.getLevel();
        Runnable refused = insert.prepare(
                clinics.save(new Clinic("Clinique Rosemont", "rosemont", "admin@rosemont.ca")));
        List<SQLException> errors = new ArrayList<>();
        List<String> logs;
        try {
            hibernate.setLevel(level == null ? null : Level.valueOf(level));
            logs = capture(() -> {
                Throwable cause = catchThrowableOfType(DataIntegrityViolationException.class, refused::run);
                while (cause != null && !(cause instanceof SQLException)) {
                    cause = cause.getCause();
                }
                errors.add((SQLException) cause);
            });
        } finally {
            hibernate.setLevel(initialLevel);
        }

        assertNoneIn(logs, SMS_PATIENT.secrets());
        // The error is still visible: logger, level, type, code and SQLState, which differ between H2 and MySQL.
        SQLException error = errors.get(0);
        assertThat((Throwable) error).isNotNull();
        assertThat(logs).filteredOn(log -> log.startsWith("ERROR " + SqlExceptionHelper.class.getName() + " "))
                .singleElement().satisfies(log -> assertThat(log).contains(error.getClass().getName(),
                        "SQL Error: " + error.getErrorCode(), "SQLState: " + error.getSQLState()));
        return error;
    }

    /** The failures of the providers are handled by the senders; this one comes from anything else. */
    @Test
    void aFailedNotificationLogsNoPatientData() throws Exception {
        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            createdId(postAs(clinic.token(), clinic.path("/waitlist"), body(clinic, SMS_PATIENT)));
            doThrow(quoting(SMS_PATIENT)).when(sender).send(any());
            postAs(clinic.token(), clinic.path("/slots/" + bookedSlot(clinic) + "/cancel"), null)
                    .andExpect(status().isOk());
        });

        assertLoggedWithoutMessages(logs, "OfferNotificationListener", "Échec d'envoi SMS");
        assertNoneIn(logs, SMS_PATIENT.secrets());
    }

    /** A retry, a last failure, an ambiguous one, a cancellation and an unexpected exception, then the alert. */
    @Test
    void theRetriesLogNoPatientData() throws Exception {
        List<String> secrets = new ArrayList<>(allSecrets());

        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            for (Patient patient : List.of(SMS_PATIENT, EMAIL_PATIENT, CLINIC_PATIENT)) {
                add(clinic, patient);
            }
            doReturn(DeliveryResult.retryable("TWILIO_HTTP_503", SMS_PATIENT.email())).when(sender).send(any());
            postAs(clinic.token(), clinic.path("/slots/" + bookedSlot(clinic) + "/cancel"), null)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.offersSent").value(3));
            secrets.addAll(tokens());
            secrets.addAll(unsubscribeTokens());
            List<Long> ids = jdbc.queryForList("SELECT id FROM notification_outbox ORDER BY id", Long.class);
            assertThat(ids).hasSize(4);
            // The clock does not move in this test.
            jdbc.update("UPDATE notification_outbox SET next_attempt_at = '2027-01-15 12:00:00'");

            doReturn(DeliveryResult.permanent("TWILIO_21211"))
                    .doReturn(DeliveryResult.ambiguous("TWILIO_READ_TIMEOUT_AMBIGUOUS"))
                    .doReturn(DeliveryResult.refused("OPTED_OUT"))
                    .doThrow(quoting(CLINIC_PATIENT)).when(sender).send(any());
            retries.dispatchDue();
            assertThat(jdbc.queryForList("SELECT status FROM notification_outbox ORDER BY id", String.class))
                    .containsExactly("FAILED", "FAILED", "CANCELLED", "FAILED");
        });

        assertThat(logs).anyMatch(log -> log.contains("NOTIFICATION_RETRY_SCHEDULED"))
                .anyMatch(log -> log.contains("NOTIFICATION_DELIVERY_FAILED") && log.contains("TWILIO_21211"))
                .anyMatch(log -> log.contains("NOTIFICATION_DELIVERY_FAILED") && log.contains("AMBIGUOUS"))
                .anyMatch(log -> log.contains("NOTIFICATION_CANCELLED"));
        assertLoggedWithoutMessages(logs, "NotificationDispatcher", "Échec d'envoi SMS");
        assertNoneIn(logs, secrets);
    }

    /** The real service, whose calls to Resend fail: nothing listens on the port. */
    @Test
    void aFailedOpsAlertLogsNoPatientDataNorAdministrator() throws Exception {
        List<String> secrets = new ArrayList<>(allSecrets());
        secrets.addAll(List.of("ops.zorblatt@example.test", "re_guard_secret"));

        List<String> logs = capture(() -> new ApplicationContextRunner()
                .withInitializer(child -> child.getBeanFactory()
                        .setConversionService(ApplicationConversionService.getSharedInstance()))
                .withParent(context)
                .withUserConfiguration(
                        Class.forName("com.creneaulibre.backend.notification.NotificationConfig"),
                        NotificationOutbox.class, NotificationDispatcher.class, OpsAlertService.class)
                // The name that Spring Boot gives it, to hide the one of the parent.
                .withBean("app.admin-" + AdminProperties.class.getName(), AdminProperties.class,
                        () -> new AdminProperties("ops.zorblatt@example.test", ""))
                .withPropertyValues("spring.profiles.active=test", "app.ops-alert.email-enabled=true",
                        "app.notifications.resend.api-key=re_guard_secret",
                        "app.notifications.resend.from-email=offres@example.test",
                        "app.notifications.resend.base-url=http://127.0.0.1:9")
                .run(child -> {
                    assertThat(child).hasNotFailed();
                    Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
                    add(clinic, SMS_PATIENT);
                    doReturn(DeliveryResult.retryable("TWILIO_HTTP_503")).when(sender).send(any());
                    postAs(clinic.token(), clinic.path("/slots/" + bookedSlot(clinic) + "/cancel"), null)
                            .andExpect(status().isOk());
                    secrets.addAll(tokens());
                    secrets.addAll(unsubscribeTokens());
                    jdbc.update("UPDATE notification_outbox SET next_attempt_at = '2027-01-15 12:00:00'");
                    doReturn(DeliveryResult.permanent("TWILIO_21211")).when(sender).send(any());
                    // The dispatcher of the child, which reports to the alert service of the child.
                    ReflectionTestUtils.invokeMethod(child.getBean(NotificationDispatcher.class), "dispatch",
                            jdbc.queryForObject("SELECT id FROM notification_outbox", Long.class));
                    child.getBean(OpsAlertService.class).sendIfDue();
                }));

        assertThat(logs).anyMatch(log -> log.contains("NOTIFICATION_DELIVERY_FAILED"))
                .anyMatch(log -> log.contains("OPS_ALERT_NOT_SENT failures=1 errorCode=RESEND_CONNECTION_FAILED"));
        assertNoneIn(logs, secrets);
    }

    /** Only the suppressed exceptions quote the patient, as when closing a resource fails too. */
    @Test
    void aSuppressedExceptionLogsNoPatientData() throws Exception {
        String values = "%s, %s, %s".formatted(SMS_PATIENT.name(), SMS_PATIENT.phone(), SMS_PATIENT.email());
        IllegalStateException cause = new IllegalStateException("cause");
        cause.addSuppressed(new UnsupportedOperationException("Refused value: " + values));
        IllegalStateException error = new IllegalStateException("outer", cause);
        error.addSuppressed(new SQLException("Refused row: " + values,
                new IllegalArgumentException("Duplicate entry: " + values)));

        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            createdId(postAs(clinic.token(), clinic.path("/waitlist"), body(clinic, SMS_PATIENT)));
            doThrow(error).when(sender).send(any());
            postAs(clinic.token(), clinic.path("/slots/" + bookedSlot(clinic) + "/cancel"), null)
                    .andExpect(status().isOk());
        });

        assertNoneIn(logs, SMS_PATIENT.secrets());
        // Still logged, with their types.
        assertThat(logs).anySatisfy(log -> assertThat(log).contains("OfferNotificationListener",
                "Suppressed: " + SQLException.class.getName(),
                "Suppressed: " + UnsupportedOperationException.class.getName()));
    }

    /**
     * As a driver does when it quotes the refused values: the patient is in the message, in those of the causes and in
     * the one of a suppressed exception.
     */
    private static RuntimeException quoting(Patient patient) {
        String values = "%s, %s, %s".formatted(patient.name(), patient.phone(), patient.email());
        RuntimeException error = new DataIntegrityViolationException("Refused row: " + values,
                new IllegalStateException("Duplicate entry: " + values,
                        new IllegalArgumentException("Refused value: " + values)));
        error.addSuppressed(new SQLException("Rollback failed: " + values));
        return error;
    }

    /** The exception of {@link #quoting} is still logged with its type, its stack trace and the types of its causes. */
    private static void assertLoggedWithoutMessages(List<String> logs, String logger, String logged) {
        assertThat(logs).anySatisfy(log -> assertThat(log).contains(logger, logged,
                DataIntegrityViolationException.class.getName(), "\tat ",
                "Caused by: " + IllegalStateException.class.getName(),
                "Caused by: " + IllegalArgumentException.class.getName(),
                "Suppressed: " + SQLException.class.getName()));
    }

    private static List<String> allSecrets() {
        return Stream.of(SMS_PATIENT, EMAIL_PATIENT, CLINIC_PATIENT).flatMap(p -> p.secrets().stream()).toList();
    }

    private long add(Session clinic, Patient patient) throws Exception {
        return createdId(postAs(clinic.token(), clinic.path("/waitlist"), body(clinic, patient)));
    }

    private ResultActions attest(Session clinic, long entryId, String channel) throws Exception {
        return postAs(clinic.token(), clinic.path("/waitlist/" + entryId + "/consent"),
                "{\"channel\": \"" + channel + "\", \"consentAttested\": true}");
    }

    /** A reply forwarded by Twilio, without its signature. */
    private static MockHttpServletRequestBuilder reply(String from, String text) {
        return post(TWILIO_WEBHOOK).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("From", from).param("Body", text);
    }

    private ResultActions receive(String from, String text) throws Exception {
        ResultActions answer = mockMvc.perform(reply(from, text).header("X-Twilio-Signature", TwilioSignatures.sign(
                TWILIO_TOKEN, "http://localhost" + TWILIO_WEBHOOK, Map.of("From", from, "Body", text))));
        applyRepliesOneMicrosecondApart();
        return answer;
    }

    private OfferNotification message(Channel channel, long entryId, Patient patient) {
        String recipient = channel == Channel.SMS ? "+1" + patient.digits() : patient.email();
        String link = "http://localhost:3000/unsubscribe/" + unsubscribeTokenOf(entryId);
        return new OfferNotification(channel, recipient, "http://localhost:3000/claim/" + tokenOf(patient),
                patient.name(), "Clinique Rosemont", "Consultation", Instant.parse("2027-01-15T14:30:00Z"),
                Instant.parse("2027-01-15T12:30:00Z"), entryId, link, link);
    }

    /** As a driver does when it quotes the refused values. */
    private static String quoting(Patient patient, String token) {
        return "Refused for " + patient.name() + ", " + patient.phone() + ", " + patient.email() + ", token " + token;
    }

    private static Throwable cause(Patient patient) {
        return new IllegalArgumentException("Duplicate entry '" + patient.email() + "'",
                new IllegalArgumentException("Duplicate entry '+1" + patient.digits() + "'"));
    }

    private ResultActions importIcs(Session clinic, String practitioner, String event) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("serviceId", clinic.serviceId());
        body.put("practitionerName", practitioner);
        body.put("icsContent", "BEGIN:VCALENDAR\r\nVERSION:2.0\r\n" + event + "END:VCALENDAR\r\n");
        return postAs(clinic.token(), clinic.path("/calendar/import-ics"), json.writeValueAsString(body));
    }

    private static String event(String times, Patient patient) {
        return "BEGIN:VEVENT\r\n" + times + details(patient) + "END:VEVENT\r\n";
    }

    private static String details(Patient patient) {
        return "SUMMARY:%s\r\nDESCRIPTION:Tel. %s\r\nATTENDEE;CN=%s:mailto:%s\r\n"
                .formatted(patient.name(), patient.phone(), patient.name(), patient.email());
    }

    /** Without it, the tests above could pass by looking at nothing. */
    @Test
    void theCaptureSeesTheMessagesAndTheCausesOfTheExceptions() throws Exception {
        List<String> logs = capture(() -> LoggerFactory.getLogger(APPLICATION + ".Probe").trace("Patient {}", "Marie",
                new IllegalStateException("outer", new IllegalArgumentException("inner +1 (514) 555-0199"))));

        assertThat(leaks(logs, List.of("marie", "outer", "5145550199", "absent")))
                .containsExactlyInAnyOrder("marie", "outer", "5145550199");
    }

    private interface Scenario {
        void run() throws Exception;
    }

    /**
     * @return everything logged meanwhile by any logger, at TRACE level; the frameworks stop at INFO, as in production,
     *         even though their own loggers are at TRACE (FrameworkLogLevelFloorFilter)
     */
    private static List<String> capture(Scenario scenario) throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        Logger application = (Logger) LoggerFactory.getLogger(APPLICATION);
        Level rootLevel = root.getLevel();
        // Null when inherited from the root.
        Level applicationLevel = application.getLevel();
        Map<Logger, Level> frameworkLevels = new HashMap<>();
        for (String name : FRAMEWORKS) {
            Logger framework = (Logger) LoggerFactory.getLogger(name);
            frameworkLevels.put(framework, framework.getLevel());
        }
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        try {
            root.setLevel(Level.TRACE);
            application.setLevel(Level.TRACE);
            frameworkLevels.keySet().forEach(framework -> framework.setLevel(Level.TRACE));
            scenario.run();
        } finally {
            frameworkLevels.forEach(Logger::setLevel);
            application.setLevel(applicationLevel);
            root.setLevel(rootLevel);
            root.detachAppender(appender);
            appender.stop();
        }
        return appender.list.stream().map(NoPatientPiiInLogsGuardTest::text).toList();
    }

    private static String text(ILoggingEvent event) {
        String message = event.getLevel() + " " + event.getLoggerName() + " " + event.getFormattedMessage() + " " + event.getMDCPropertyMap()
                + " " + event.getKeyValuePairs();
        // With the messages of all its causes.
        return event.getThrowableProxy() == null
                ? message : message + "\n" + ThrowableProxyUtil.asString(event.getThrowableProxy());
    }

    private static void assertNoneIn(List<String> logs, List<String> secrets) {
        assertThat(leaks(logs, secrets)).as("patient data found in the logs, by level and logger:%n%s",
                describeLeaks(logs, secrets)).isEmpty();
    }

    /** One line per level and logger: at TRACE level, the whole logs would hide which ones have to be fixed. */
    private static String describeLeaks(List<String> logs, List<String> secrets) {
        Map<String, Integer> events = new TreeMap<>();
        Map<String, Set<String>> found = new TreeMap<>();
        for (String log : logs) {
            List<String> leaked = leaks(List.of(log), secrets);
            if (!leaked.isEmpty()) {
                String source = String.join(" ", List.of(log.split(" ", 3)).subList(0, 2));
                events.merge(source, 1, Integer::sum);
                found.computeIfAbsent(source, key -> new TreeSet<>()).addAll(leaked);
            }
        }
        return events.entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue() + " event(s) with " + found.get(entry.getKey()))
                .collect(Collectors.joining("\n"));
    }

    /** Ignores the case, and the separators that a phone number may contain. */
    private static List<String> leaks(List<String> logs, List<String> secrets) {
        String all = String.join("\n", logs).toLowerCase(Locale.ROOT);
        String compact = all.replaceAll("[ ().-]", "");
        return secrets.stream().filter(secret -> {
            String wanted = secret.toLowerCase(Locale.ROOT);
            return all.contains(wanted) || compact.contains(wanted);
        }).toList();
    }

    private long bookedSlot(Session clinic) throws Exception {
        return createdId(postAs(clinic.token(), clinic.path("/slots"),
                slotBody(clinic.serviceId(), "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));
    }

    private List<String> tokens() {
        return jdbc.queryForList("SELECT token FROM slot_offers", String.class);
    }

    private List<String> unsubscribeTokens() {
        return jdbc.queryForList("SELECT unsubscribe_token FROM waitlist_entries", String.class);
    }

    private String unsubscribeTokenOf(long entryId) {
        return jdbc.queryForObject(
                "SELECT unsubscribe_token FROM waitlist_entries WHERE id = ?", String.class, entryId);
    }

    private String tokenOf(Patient patient) {
        return jdbc.queryForObject("""
                SELECT o.token FROM slot_offers o JOIN waitlist_entries e ON e.id = o.waitlist_entry_id
                WHERE e.patient_name = ?
                """, String.class, patient.name());
    }

    private static String body(Session clinic, Patient patient) {
        return """
                {"serviceId": %d, "patientName": "%s", "patientEmail": "%s", "patientPhone": "%s",
                 "notifyChannel": "%s", "consent": true, "smsConsentAttested": true, "emailConsentAttested": true}
                """.formatted(clinic.serviceId(), patient.name(), patient.email(), patient.phone(), patient.channel());
    }

    /** Twilio delivery status callbacks and the clinic deliveries API must never log patient PII. */
    @Test
    void theDeliveryStatusWebhookAndDeliveriesApiLogNoPatientData() throws Exception {
        List<String> secrets = new ArrayList<>(allSecrets());
        secrets.add(TWILIO_TOKEN);

        List<String> logs = capture(() -> {
            Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
            add(clinic, SMS_PATIENT);
            add(clinic, EMAIL_PATIENT);
            long slot = bookedSlot(clinic);
            doReturn(DeliveryResult.sent("SMGUARD0001")).when(sender).send(any());
            // Use distinct SIDs via DB update after send, or simple null SID then set explicitly.
            doReturn(DeliveryResult.sent()).when(sender).send(any());
            postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.offersSent").value(2));
            long deadline = System.currentTimeMillis() + 5_000;
            while (System.currentTimeMillis() < deadline) {
                Integer pending = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM notification_outbox WHERE status = 'PENDING'", Integer.class);
                if (pending != null && pending == 0) break;
                Thread.sleep(20);
            }
            jdbc.update("UPDATE notification_outbox SET provider_message_id = 'SMGUARD0001' WHERE channel = 'SMS'");
            secrets.addAll(tokens());
            secrets.addAll(unsubscribeTokens());

            // Unsigned / invalid signature -> 403
            mockMvc.perform(post("/api/webhooks/twilio/status")
                            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                            .param("MessageSid", "SMGUARD0001")
                            .param("MessageStatus", "failed")
                            .param("To", SMS_PATIENT.phone())
                            .param("Body", SMS_PATIENT.name()))
                    .andExpect(error(403, "INVALID_SIGNATURE"));

            // Unknown SID -> 200
            Map<String, String> unknownParams = Map.of(
                    "MessageSid", "SMUNKNOWN999",
                    "MessageStatus", "delivered",
                    "To", SMS_PATIENT.phone());
            mockMvc.perform(signedStatusCallback(unknownParams)).andExpect(status().isOk());

            // Valid FAILED callback carrying patient phone/name in extra params & ErrorCode -> 200 + alert
            Map<String, String> failParams = Map.of(
                    "MessageSid", "SMGUARD0001",
                    "MessageStatus", "undelivered",
                    "ErrorCode", "30003",
                    "To", SMS_PATIENT.phone(),
                    "Body", SMS_PATIENT.name());
            mockMvc.perform(signedStatusCallback(failParams)).andExpect(status().isOk());

            // Clinic deliveries endpoint -> 200
            getAs(clinic.token(), "/api/slots/" + slot + "/deliveries").andExpect(status().isOk());
        });

        assertThat(logs).anyMatch(log -> log.contains("NOTIFICATION_DELIVERY_FAILED"));
        assertNoneIn(logs, secrets);
    }

    private static MockHttpServletRequestBuilder signedStatusCallback(Map<String, String> params) throws Exception {
        String sig = TwilioSignatures.sign(TWILIO_TOKEN, "http://localhost/api/webhooks/twilio/status", params);
        MockHttpServletRequestBuilder req = post("/api/webhooks/twilio/status")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .header("X-Twilio-Signature", sig);
        params.forEach(req::param);
        return req;
    }
}
