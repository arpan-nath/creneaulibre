package com.creneaulibre.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AdminPropertiesTest {

    private static final String TOKEN = "s3cret-stats-token";

    @EnableConfigurationProperties(AdminProperties.class)
    static class Config {
    }

    @Test
    void parsesTheEmailsIgnoringCaseSpacesAndBlanks() {
        AdminProperties admin = new AdminProperties("  Admin@Example.com , ,ops@example.com,, ADMIN@example.com ", "");

        assertThat(admin.normalizedEmails()).containsExactlyInAnyOrder("admin@example.com", "ops@example.com");
        assertThat(admin.isAdminEmail("admin@example.com")).isTrue();
        assertThat(admin.isAdminEmail(" ADMIN@EXAMPLE.COM ")).isTrue();
        assertThat(admin.isAdminEmail("ops@example.com")).isTrue();
        assertThat(admin.isAdminEmail("other@example.com")).isFalse();
        assertThat(admin.isAdminEmail("admin@example.com,ops@example.com")).isFalse();
        assertThat(admin.isAdminEmail("")).isFalse();
        assertThat(admin.isAdminEmail(null)).isFalse();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", " , ,"})
    void hasNoAdminByDefault(String emails) {
        AdminProperties admin = new AdminProperties(emails, null);

        assertThat(admin.normalizedEmails()).isEmpty();
        assertThat(admin.isAdminEmail("admin@example.com")).isFalse();
        assertThat(admin.isAdminEmail("")).isFalse();
        assertThat(admin.isAdminEmail(null)).isFalse();
    }

    @Test
    void acceptsOnlyTheExactToken() {
        AdminProperties admin = new AdminProperties("", TOKEN);

        assertThat(admin.matchesToken(TOKEN)).isTrue();
        for (String wrong : new String[] {null, "", " ", "wrong", TOKEN + "x", TOKEN.substring(1),
                TOKEN.toUpperCase(), " " + TOKEN}) {
            assertThat(admin.matchesToken(wrong)).as("%s", wrong).isFalse();
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    void aBlankTokenDisablesTheHeader(String configured) {
        AdminProperties admin = new AdminProperties("", configured);

        assertThat(admin.matchesToken(configured)).isFalse();
        assertThat(admin.matchesToken("")).isFalse();
        assertThat(admin.matchesToken(null)).isFalse();
        assertThat(admin.matchesToken("null")).isFalse();
    }

    @Test
    void neverPrintsItsValues() {
        assertThat(new AdminProperties("admin@example.com", TOKEN).toString())
                .doesNotContainIgnoringCase("admin@example.com").doesNotContain("example").doesNotContain(TOKEN);
    }

    /** Loads the real application.yml, without any profile. */
    @Test
    void readsTheEnvironmentVariables() {
        ApplicationContextRunner context = new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(Config.class);

        context.withPropertyValues("ADMIN_EMAILS=a@example.com, B@example.com", "ADMIN_STATS_TOKEN=" + TOKEN)
                .run(started -> {
                    AdminProperties admin = started.getBean(AdminProperties.class);
                    assertThat(admin.normalizedEmails()).containsExactlyInAnyOrder("a@example.com", "b@example.com");
                    assertThat(admin.matchesToken(TOKEN)).isTrue();
                });
        context.withPropertyValues("ADMIN_EMAILS=", "ADMIN_STATS_TOKEN=").run(started -> {
            AdminProperties admin = started.getBean(AdminProperties.class);
            assertThat(admin.normalizedEmails()).isEmpty();
            assertThat(admin.matchesToken("")).isFalse();
        });
    }
}
