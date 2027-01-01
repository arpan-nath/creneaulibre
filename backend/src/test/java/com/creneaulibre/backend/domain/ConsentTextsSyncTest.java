package com.creneaulibre.backend.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The patients consent to the texts that the frontend displays, and the version stored with their consent refers to
 * {@link ConsentTexts}: both must be identical. If this test fails, change both sides, and
 * {@link ConsentTexts#CURRENT_VERSION}.
 *
 * <p>Only reads the frontend. A missing file is a failure, not a skipped test.
 */
class ConsentTextsSyncTest {

    /** Relative to backend/, where Maven runs the tests. */
    private static final Path DICTIONARIES = Path.of("..", "frontend", "src", "i18n", "dictionaries.ts");

    /** What the frontend must display in one language. */
    private record Expected(String declaration, String consent, String stopNotice, String consentSms,
            String consentEmail, String attestSms, String attestEmail, String doneTitle) {
    }

    private static final Expected FR = new Expected("const fr = {",
            ConsentTexts.PUBLIC_WAITLIST_CONSENT_FR, ConsentTexts.SMS_STOP_NOTICE_FR,
            ConsentTexts.PUBLIC_WAITLIST_CONSENT_SMS_FR, ConsentTexts.PUBLIC_WAITLIST_CONSENT_EMAIL_FR,
            ConsentTexts.CLINIC_ATTESTATION_SMS_FR, ConsentTexts.CLINIC_ATTESTATION_EMAIL_FR,
            ConsentTexts.EMAIL_UNSUBSCRIBED_FR);

    private static final Expected EN = new Expected("const en: Dictionary = {",
            ConsentTexts.PUBLIC_WAITLIST_CONSENT_EN, ConsentTexts.SMS_STOP_NOTICE_EN,
            ConsentTexts.PUBLIC_WAITLIST_CONSENT_SMS_EN, ConsentTexts.PUBLIC_WAITLIST_CONSENT_EMAIL_EN,
            ConsentTexts.CLINIC_ATTESTATION_SMS_EN, ConsentTexts.CLINIC_ATTESTATION_EMAIL_EN,
            ConsentTexts.EMAIL_UNSUBSCRIBED_EN);

    @Test
    void theFrontendDisplaysTheTextsOfTheBackend() throws IOException {
        assertInSync(Files.readString(DICTIONARIES));
    }

    // The test itself, on both generations of the frontend

    @Test
    void acceptsBothGenerationsOfTheFrontend() {
        assertInSync(singleCheckbox());
        assertInSync(oneCheckboxPerChannel());
    }

    @ParameterizedTest
    @ValueSource(strings = {"J'autorise", "I authorize", "Répondez STOP", "Reply STOP", "    consent:"})
    void detectsAChangeOfTheSingleCheckbox(String fragment) {
        assertChangeDetected(singleCheckbox(), fragment);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "J'accepte de recevoir des alertes de {clinic} par SMS", "Chaque courriel contient",
            "I can unsubscribe at any time", "Each email contains", "messages de {clinic} par SMS",
            "messages de {clinic} par courriel", "by text message (SMS) about", "by email about", "Vous êtes désinscrit",
            "You are unsubscribed", "consentSms:", "consentEmail:", "attestSms:", "attestEmail:", "doneTitle:",
            "  unsubscribe: {"})
    void detectsAChangeOfTheCheckboxesPerChannel(String fragment) {
        assertChangeDetected(oneCheckboxPerChannel(), fragment);
    }

    private static void assertChangeDetected(String dictionaries, String fragment) {
        assertThat(dictionaries).contains(fragment);
        String changed = dictionaries.replaceFirst(Pattern.quote(fragment), "    changed: ");
        assertThatThrownBy(() -> assertInSync(changed)).isInstanceOf(AssertionError.class);
    }

    private static void assertInSync(String dictionaries) {
        String source = dictionaries.replace("\r\n", "\n");
        for (Expected expected : List.of(FR, EN)) {
            String language = block(source, Pattern.quote(expected.declaration()), "");
            String form = block(language, " {2}publicWaitlist: \\{", "  ");
            List<String> consent = texts(form, "consent");
            if (!consent.isEmpty()) {
                assertThat(consent).containsExactly(expected.consent());
                assertThat(consent.getFirst()).contains(expected.stopNotice());
            }
            boolean perChannel = !texts(form, "consentSms").isEmpty() || !texts(form, "consentEmail").isEmpty()
                    || !texts(language, "attestSms").isEmpty() || !texts(language, "attestEmail").isEmpty()
                    || language.contains("\n  unsubscribe: {");
            // All these texts come together. Without either generation, a key was renamed and nothing is checked.
            assertThat(perChannel || !consent.isEmpty()).as("a known consent text in " + expected.declaration())
                    .isTrue();
            if (perChannel) {
                assertThat(texts(form, "consentSms")).containsExactly(expected.consentSms());
                assertThat(texts(form, "consentEmail")).containsExactly(expected.consentEmail());
                assertThat(texts(language, "attestSms")).containsExactly(expected.attestSms());
                assertThat(texts(language, "attestEmail")).containsExactly(expected.attestEmail());
                assertThat(texts(block(language, " {2}unsubscribe: \\{", "  "), "doneTitle"))
                        .containsExactly(expected.doneTitle());
            }
        }
    }

    /** Content of an object literal, which ends at the first closing brace with the same indentation. */
    private static String block(String source, String opening, String indentation) {
        Matcher block = Pattern.compile("^" + opening + "\\n(.*?)^" + indentation + "\\}",
                Pattern.MULTILINE | Pattern.DOTALL).matcher(source);
        assertThat(block.find()).as("block " + opening).isTrue();
        // With a line break first, so that each key follows one.
        return "\n" + block.group(1);
    }

    /** All the values of a key; anything but a single string literal is a failure. */
    private static List<String> texts(String block, String key) {
        List<MatchResult> keys = Pattern.compile("\\n *" + key + ":").matcher(block).results().toList();
        return keys.stream().map(found -> {
            Matcher literal = Pattern.compile("\\s*(\"(?:[^\"\\\\\\n]|\\\\.)*\"),\\n")
                    .matcher(block).region(found.end(), block.length());
            assertThat(literal.lookingAt()).as("a string literal for " + key).isTrue();
            return unquote(literal.group(1));
        }).toList();
    }

    private static String unquote(String literal) {
        try {
            return new ObjectMapper().readValue(literal, String.class);
        } catch (JsonProcessingException e) {
            throw new AssertionError("Unsupported string literal: " + literal, e);
        }
    }

    private static String singleCheckbox() {
        return dictionaries("""
                  publicWaitlist: {
                    consent:
                      "%s",
                    consentPrivacy: "x",
                  },
                """.formatted(FR.consent()), """
                  publicWaitlist: {
                    consent:
                      "%s",
                    consentPrivacy: "x",
                  },
                """.formatted(EN.consent()));
    }

    private static String oneCheckboxPerChannel() {
        return dictionaries(perChannel(FR), perChannel(EN));
    }

    private static String perChannel(Expected texts) {
        return """
                  publicWaitlist: {
                    consentSms:
                      "%s",
                    consentEmail: "%s",
                  },
                  unsubscribe: {
                    doneTitle: "%s",
                  },
                  dashboard: {
                    attestSms: "%s",
                    attestEmail:
                      "%s",
                  },
                """.formatted(texts.consentSms(), texts.consentEmail(), texts.doneTitle(), texts.attestSms(),
                texts.attestEmail());
    }

    private static String dictionaries(String french, String english) {
        return FR.declaration() + "\n" + french + "};\n\n" + EN.declaration() + "\n" + english
                + "};\n";
    }
}
