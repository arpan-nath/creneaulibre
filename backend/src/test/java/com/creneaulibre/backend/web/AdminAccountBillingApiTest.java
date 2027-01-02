package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.billing.StripeSpyTestConfig;
import com.creneaulibre.backend.security.AdminProperties;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;

/** The non-demo clinic whose OWNER is listed in ADMIN_EMAILS needs no subscription. */
@TestPropertySource(properties = {
        "app.admin.emails=" + AdminAccountBillingApiTest.ADMINS,
        "spring.datasource.hikari.maximum-pool-size=4"})
@Import(StripeSpyTestConfig.class)
class AdminAccountBillingApiTest extends StripeApiTestSupport {

    static final String ADMINS = " OWNER@Listed.example ,listed-staff@listed.example";
    static final String OWNER = "owner@listed.example";

    @MockitoSpyBean
    private AdminProperties admin;

    @Autowired
    private ApplicationContext context;

    private Session owner;
    private Session normal;
    private Object stripeSpy;

    @BeforeEach
    void clinics() throws Exception {
        reset(admin);
        owner = register("Clinique Interne", OWNER);
        normal = clinic;
        stripeSpy = context.getBean("stripeClient");
        clearInvocations(stripeSpy);
    }

    @AfterEach
    void restore() {
        reset(admin);
    }

    /** Replaces the configured ADMIN_EMAILS, keeping the real matching rules. */
    private void setAdmins(String emails) {
        AdminProperties replacement = new AdminProperties(emails, "");
        doReturn(replacement.normalizedEmails()).when(admin).normalizedEmails();
        doAnswer(call -> replacement.isAdminEmail(call.getArgument(0))).when(admin).isAdminEmail(any());
    }

    @Test
    void anAdminAccountCanCancelAfterItsTrial() throws Exception {
        createdId(postAs(owner.token(), owner.path("/waitlist"), entryBody(owner.serviceId(), "Marie")));
        expireAll();
        Map<String, Object> before = clinicRow(owner);

        cancel(owner).andExpect(status().isOk()).andExpect(jsonPath("$.offersSent").value(1));

        assertThat(clinicRow(owner)).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PAST_DUE", "CANCELED"})
    void anAdminAccountIsExemptWhateverItsSubscriptionStatus(String subscription) throws Exception {
        jdbc.update("UPDATE clinics SET subscription_status = ?, trial_ends_at = NULL WHERE id = ?",
                subscription, owner.clinicId());

        cancel(owner).andExpect(status().isOk());
    }

    @Test
    void aNormalClinicStillNeedsASubscriptionAfterItsTrial() throws Exception {
        // The contact email of the clinic does not make it an admin account: only its OWNER does.
        jdbc.update("UPDATE clinics SET contact_email = 'listed-staff@listed.example' WHERE id = ?",
                normal.clinicId());
        expireAll();

        cancel(normal).andExpect(error(402, "SUBSCRIPTION_REQUIRED"));

        assertThat(jdbc.queryForObject("SELECT status FROM slots WHERE clinic_id = ?", String.class,
                normal.clinicId())).isEqualTo("BOOKED");
        assertAdmin(normal, false);
    }

    @Test
    void aDemoClinicIsNeverAnAdminAccount() throws Exception {
        jdbc.update("UPDATE users SET email = 'former-owner@listed.example' WHERE clinic_id = ?", owner.clinicId());
        Session demo = demo();
        jdbc.update("UPDATE users SET email = ? WHERE clinic_id = ? AND role = 'OWNER'", OWNER, demo.clinicId());
        assertThat(jdbc.queryForObject("SELECT is_demo FROM clinics WHERE id = ?", Boolean.class,
                demo.clinicId())).isTrue();
        expireAll();

        assertAdmin(demo, false);
        cancel(demo).andExpect(error(402, "SUBSCRIPTION_REQUIRED"));
        checkout(demo, "SOLO").andExpect(error(403, "FORBIDDEN"));
        verifyNoInteractions(stripeSpy);
        assertThat(CALLS).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"OWNER@LISTED.EXAMPLE", "OwNeR@Listed.Example"})
    void recognizesTheOwnerRegardlessOfCase(String stored) throws Exception {
        jdbc.update("UPDATE users SET email = ? WHERE clinic_id = ?", stored, owner.clinicId());
        setAdmins("oWnEr@lIsTeD.eXaMpLe");
        expireAll();

        assertAdmin(owner, true);
        cancel(owner).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "someone-else@listed.example"})
    void removingTheEmailFromTheAdminsRestoresTheSubscriptionCheck(String remaining) throws Exception {
        expireAll();
        assertAdmin(owner, true);
        Session staff = addStaff(owner, "reception@listed.example");
        cancel(staff).andExpect(status().isOk());

        setAdmins(remaining);

        assertAdmin(owner, false);
        assertAdmin(staff, false);
        cancel(owner).andExpect(error(402, "SUBSCRIPTION_REQUIRED"));
        checkout(owner, "SOLO").andExpect(status().isOk());
        assertThat(CALLS).hasSize(1);
    }

    @Test
    void aStaffMemberOfTheAdminClinicDoesNotMakeAnotherClinicAnAdminAccount() throws Exception {
        Session staff = addStaff(owner, "reception@listed.example");
        Session other = register("Clinique Autre", "other@example.com");
        expireAll();

        // The staff member shares the admin status of its own clinic, and only of that one.
        assertAdmin(staff, true);
        postAs(staff.token(), normal.path("/slots/" + slot(normal) + "/cancel"), null)
                .andExpect(error(403, "FORBIDDEN"));
        getAs(staff.token(), normal.path("/billing")).andExpect(error(403, "FORBIDDEN"));
        assertAdmin(normal, false);
        cancel(normal).andExpect(error(402, "SUBSCRIPTION_REQUIRED"));

        // The same person becomes STAFF of a normal clinic, then OWNER of another one.
        moveUser("reception@listed.example", normal, "STAFF");
        assertAdmin(normal, false);
        cancel(normal).andExpect(error(402, "SUBSCRIPTION_REQUIRED"));

        moveUser("reception@listed.example", other, "OWNER");
        assertAdmin(other, false);
        cancelAs("reception@listed.example", other).andExpect(error(402, "SUBSCRIPTION_REQUIRED"));
        assertThat(read(getAs(login("reception@listed.example"), "/api/auth/me")
                .andExpect(status().isOk())).get("adminAccount").booleanValue()).isFalse();
    }

    @Test
    void aListedStaffMemberDoesNotMakeItsClinicAnAdminAccount() throws Exception {
        Session staff = addStaff(normal, "listed-staff@listed.example");
        expireAll();

        assertAdmin(normal, false);
        assertAdmin(staff, false);
        cancel(staff).andExpect(error(402, "SUBSCRIPTION_REQUIRED"));
        cancel(normal).andExpect(error(402, "SUBSCRIPTION_REQUIRED"));
        checkout(normal, "SOLO").andExpect(status().isOk());
    }

    @Test
    void anAdminOwnerMovedOutOfTheRoleNoLongerMakesItsClinicAnAdminAccount() throws Exception {
        addStaff(owner, "reception@listed.example");
        moveUser("reception@listed.example", owner, "OWNER");
        moveUser(OWNER, owner, "STAFF");
        expireAll();

        assertAdmin(owner, false);
        cancel(owner).andExpect(error(402, "SUBSCRIPTION_REQUIRED"));
    }

    @Test
    void meAndBillingDescribeTheAdminStatusOfTheClinic() throws Exception {
        assertAdmin(owner, true);
        assertAdmin(normal, false);
        Session demo = demo();
        assertAdmin(demo, false);

        getAs(owner.token(), "/api/auth/me").andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionPlan").value("TRIAL"))
                .andExpect(jsonPath("$.subscriptionStatus").value("TRIALING"));
        getAs(owner.token(), owner.path("/billing")).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("TRIAL"))
                .andExpect(jsonPath("$.status").value("TRIALING"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SOLO", "CLINIC"})
    void anAdminAccountCannotStartACheckout(String plan) throws Exception {
        List<Map<String, Object>> before = jdbc.queryForList("SELECT * FROM clinics ORDER BY id");

        checkout(owner, plan).andExpect(error(409, "ADMIN_ACCOUNT"))
                .andExpect(jsonPath("$.message").value(
                        "Ce compte administrateur est exempté d'abonnement : aucun abonnement n'est nécessaire."));

        verifyNoInteractions(stripeSpy);
        assertThat(CALLS).isEmpty();
        assertThat(jdbc.queryForList("SELECT * FROM clinics ORDER BY id")).isEqualTo(before);

        // The mock is connected: a normal clinic still reaches Stripe.
        checkout(normal, plan).andExpect(status().isOk());
        assertThat(mockingDetails(stripeSpy).getInvocations()).hasSize(1);
        assertThat(CALLS).hasSize(1);
        clearInvocations(stripeSpy);
    }

    @Test
    void anAdminAccountThatAlreadySubscribedCannotStartAnotherCheckout() throws Exception {
        jdbc.update("UPDATE clinics SET stripe_customer_id = 'cus_admin', subscription_status = 'ACTIVE'"
                + " WHERE id = ?", owner.clinicId());

        checkout(owner, "SOLO").andExpect(error(409, "ADMIN_ACCOUNT"));

        verifyNoInteractions(stripeSpy);
        assertThat(CALLS).isEmpty();
    }

    private void assertAdmin(Session session, boolean expected) throws Exception {
        JsonNode me = read(getAs(session.token(), "/api/auth/me").andExpect(status().isOk()));
        JsonNode summary = read(getAs(session.token(), session.path("/billing")).andExpect(status().isOk()));
        for (JsonNode response : List.of(me, summary)) {
            assertThat(response.get("adminAccount")).as(response.toString()).isNotNull();
            assertThat(response.get("adminAccount").isBoolean()).isTrue();
            assertThat(response.get("adminAccount").booleanValue()).as(response.toString()).isEqualTo(expected);
        }
    }

    private long slot(Session session) throws Exception {
        return createdId(postAs(session.token(), session.path("/slots"),
                slotBody(session.serviceId(), "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));
    }

    private ResultActions cancel(Session session) throws Exception {
        long id = slot(session);
        return postAs(session.token(), session.path("/slots/" + id + "/cancel"), null);
    }

    private ResultActions cancelAs(String email, Session session) throws Exception {
        long id = slot(session);
        return postAs(login(email), session.path("/slots/" + id + "/cancel"), null);
    }

    private String login(String email) throws Exception {
        return read(postAs(null, "/api/auth/login", """
                {"email": "%s", "password": "%s"}
                """.formatted(email, PASSWORD)).andExpect(status().isOk())).get("token").asText();
    }

    private void moveUser(String email, Session to, String role) {
        assertThat(jdbc.update("UPDATE users SET clinic_id = ?, role = ? WHERE email = ?",
                to.clinicId(), role, email)).isEqualTo(1);
    }

    private ResultActions checkout(Session session, String plan) throws Exception {
        return postAs(session.token(), session.path("/billing/checkout"), "{\"plan\": \"" + plan + "\"}");
    }

    private void expireAll() {
        jdbc.update("UPDATE clinics SET trial_ends_at = ?", LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
    }

    private Map<String, Object> clinicRow(Session session) {
        return jdbc.queryForMap("SELECT * FROM clinics WHERE id = ?", session.clinicId());
    }

}
