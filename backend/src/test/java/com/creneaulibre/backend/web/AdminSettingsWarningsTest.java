package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

/** Warnings logged at startup, whose event is published again here once the accounts exist. */
@TestPropertySource(properties = {
        "app.admin.emails= Owner@Listed.example , ,staff@listed.example,demo@listed.example,nobody@listed.example",
        "app.admin.stats-token=" + AdminSettingsWarningsTest.SHORT_TOKEN,
        "spring.datasource.hikari.maximum-pool-size=4"})
@ExtendWith(OutputCaptureExtension.class)
class AdminSettingsWarningsTest extends ApiTestSupport {

    static final String SHORT_TOKEN = "too-short-token";

    @Autowired
    private ConfigurableApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void warnsAboutEachEntryWithoutARealOwner(CapturedOutput output) throws Exception {
        Session owner = register("Listed", "owner@listed.example");
        addStaff(owner, "staff@listed.example");
        jdbc.update("UPDATE users SET email = 'demo@listed.example' WHERE clinic_id = ?", demo().clinicId());

        List<String> warnings = warningsAtStartup(output);

        // Blank entries are not numbered. The first entry is the only one with an account that gives access.
        assertThat(warnings).filteredOn(line -> line.contains("ADMIN_EMAILS"))
                .satisfiesExactly(
                        line -> assertThat(line).contains("entry #2"),
                        line -> assertThat(line).contains("entry #3"),
                        line -> assertThat(line).contains("entry #4"));
        assertThat(String.join("\n", warnings)).doesNotContainIgnoringCase("listed.example");
    }

    @Test
    void warnsAboutAShortToken(CapturedOutput output) {
        assertThat(warningsAtStartup(output)).filteredOn(line -> line.contains("ADMIN_STATS_TOKEN"))
                .singleElement().asString().contains("32");
        assertThat(output).doesNotContain(SHORT_TOKEN);
    }

    private List<String> warningsAtStartup(CapturedOutput output) {
        int start = output.getAll().length();
        context.publishEvent(new ApplicationReadyEvent(
                new SpringApplication(), new String[0], context, Duration.ZERO));
        return output.getAll().substring(start).lines().filter(line -> line.contains(" WARN ")).toList();
    }
}
