package com.creneaulibre.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AdminPropertiesTest {

    private static final String TOKEN = "s3cret-stats-token-of-32-letters";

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
    void ignoresATokenShorterThan32Characters() {
        String tooShort = "x".repeat(31);
        String shortest = "x".repeat(32);

        assertThat(new AdminProperties("", tooShort).matchesToken(tooShort)).isFalse();
        assertThat(new AdminProperties("", shortest).matchesToken(shortest)).isTrue();
    }

    /** Whatever the default locale, "I" becomes "i" and not the dotless "\u0131" of Turkish. */
    @Test
    void ignoresTheDefaultLocale() {
        Locale initial = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            AdminProperties admin = new AdminProperties("ADMIN@EXAMPLE.COM", "");

            assertThat(admin.isAdminEmail("admin@example.com")).isTrue();
            assertThat(admin.isAdminEmail("adm\u0131n@example.com")).isFalse();
        } finally {
            Locale.setDefault(initial);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\u0430dmin@example.com", "adm\u0456n@example.com", "adm\u0131n@example.com", "ADM\u0130N@example.com",
            "ad\u200Bmin@example.com", "admin\u200D@example.com", "\uFEFFadmin@example.com",
            "\uFF41dmin@example.com", "admin@example\uFF0Ecom", "andre\u0301@example.com", "andre@example.com"})
    void refusesLookAlikes(String email) {
        AdminProperties admin = new AdminProperties("admin@example.com,andr\u00E9@example.com", "");

        assertThat(admin.isAdminEmail(email)).isFalse();
        assertThat(admin.isAdminEmail("andr\u00E9@example.com")).isTrue();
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
