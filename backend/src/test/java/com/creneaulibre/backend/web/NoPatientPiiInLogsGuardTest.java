package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.creneaulibre.backend.service.OfferExpirationService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;

/**
 * Guard: no name, phone, email or offer token of a patient in the technical logs, over the whole life of an offer. The
 * sender is the real one of the test profile; those of Twilio, Resend and the webhook, including their failures, are
 * covered by NativeProvidersTest and NotificationSenderTest.
 */
class NoPatientPiiInLogsGuardTest extends ApiTestSupport {

    private static final String APPLICATION = "com.creneaulibre";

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

    @Autowired
    private OfferExpirationService expiration;

    @Autowired
    private JdbcTemplate jdbc;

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
                    .andExpect(error(400, "VALIDATION_ERROR"));
            long added = createdId(postAs(clinic.token(), clinic.path("/waitlist"), body(clinic, CLINIC_PATIENT)));

            long slot = bookedSlot(clinic);
            postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.offersSent").value(3));
            secrets.addAll(tokens());
            String winner = tokenOf(SMS_PATIENT);
            getAs(null, "/api/public/offers/" + winner).andExpect(status().isOk());
            postAs(null, "/api/public/offers/" + winner + "/claim", null).andExpect(status().isOk());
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
        });

        assertThat(logs).anyMatch(log -> log.contains("Demo clinic"));
        assertNoneIn(logs, secrets);
    }

    /** Without it, the two tests above could pass by looking at nothing. */
    @Test
    void theCaptureSeesTheMessagesAndTheCausesOfTheExceptions() throws Exception {
        List<String> logs = capture(() -> LoggerFactory.getLogger(APPLICATION + ".Probe").debug("Patient {}", "Marie",
                new IllegalStateException("outer", new IllegalArgumentException("inner +1 (514) 555-0199"))));

        assertThat(leaks(logs, List.of("marie", "outer", "5145550199", "absent")))
                .containsExactlyInAnyOrder("marie", "outer", "5145550199");
    }

    private interface Scenario {
        void run() throws Exception;
    }

    /** @return everything logged meanwhile by any logger, with the application at DEBUG level */
    private static List<String> capture(Scenario scenario) throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        Logger application = (Logger) LoggerFactory.getLogger(APPLICATION);
        Level level = application.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        application.setLevel(Level.DEBUG);
        try {
            scenario.run();
        } finally {
            application.setLevel(level);
            root.detachAppender(appender);
            appender.stop();
        }
        return appender.list.stream().map(NoPatientPiiInLogsGuardTest::text).toList();
    }

    private static String text(ILoggingEvent event) {
        String message = event.getLoggerName() + " " + event.getFormattedMessage() + " " + event.getMDCPropertyMap()
                + " " + event.getKeyValuePairs();
        // With the messages of all its causes.
        return event.getThrowableProxy() == null
                ? message : message + "\n" + ThrowableProxyUtil.asString(event.getThrowableProxy());
    }

    private static void assertNoneIn(List<String> logs, List<String> secrets) {
        assertThat(leaks(logs, secrets)).as("patient data found in the logs:%n%s", String.join("\n", logs)).isEmpty();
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

    private String tokenOf(Patient patient) {
        return jdbc.queryForObject("""
                SELECT o.token FROM slot_offers o JOIN waitlist_entries e ON e.id = o.waitlist_entry_id
                WHERE e.patient_name = ?
                """, String.class, patient.name());
    }

    private static String body(Session clinic, Patient patient) {
        return """
                {"serviceId": %d, "patientName": "%s", "patientEmail": "%s", "patientPhone": "%s",
                 "notifyChannel": "%s", "consent": true}
                """.formatted(clinic.serviceId(), patient.name(), patient.email(), patient.phone(), patient.channel());
    }
}
