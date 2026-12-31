package com.creneaulibre.backend.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ContactNormalizerTest {

    @ParameterizedTest
    @CsvSource({
            "514 555-0199,             +15145550199",
            "(514) 555-0199,           +15145550199",
            "514.555.0199,             +15145550199",
            "1-514-555-0199,           +15145550199",
            "1 (514) 555 0199,         +15145550199",
            "+15145550199,             +15145550199",
            "' +1 (514) 555-0199 ',    +15145550199",
            "+1\u00a0514\u202f555\u20110199, +15145550199",
            "+33612345678,             +33612345678",
            "+442071838750,            +442071838750",
            "+23456789,                +23456789",
            "+234567890123456,         +234567890123456"})
    void normalizesPhonesToE164(String value, String expected) {
        assertThat(ContactNormalizer.phone(value)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "marie@example.com,                 marie@example.com",
            "' Marie.Tremblay+tag@Example.COM ', marie.tremblay+tag@example.com",
            "o'neil@clinique-rosemont.qc.ca,    o'neil@clinique-rosemont.qc.ca",
            "hélène@société.ca,                 hélène@société.ca"})
    void normalizesEmails(String value, String expected) {
        assertThat(ContactNormalizer.email(value)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "", "  ", "not-an-email", "example.com", "@", "@example.com", "marie@", "marie@example", "marie@.com",
            "marie@example.", "marie@example..com", "a@b@example.com", "marie@@example.com", "marie gagnon@example.com",
            "marie@exam ple.com", "marie@example.com\r\nBcc: x@example.com", "marie@exa\tmple.com",
            "marie\u0000@example.com", "marie\u00a0gagnon@example.com", "marie\u200b@example.com"})
    void rejectsInvalidEmails(String value) {
        assertThat(ContactNormalizer.email(value)).isNull();
    }

    /** Longer than the column; also a stack overflow in a careless regular expression. */
    @Test
    void rejectsAnEndlessEmail() {
        assertThat(ContactNormalizer.email("a@" + "b.".repeat(100_000) + "com")).isNull();
        assertThat(ContactNormalizer.email("a".repeat(243) + "@example.com")).hasSize(255);
        assertThat(ContactNormalizer.email("a".repeat(244) + "@example.com")).isNull();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "", "  ", "( ) - .", "abc", "514 555-019a", "555-0199", "+1234567", "+1234567890123456", "+0123456789",
            "+", "++15145550199", "15145550199+", "25145550199", "0033612345678", "514555019", "+1/514/5550199", "514/555-0199",
            // Ten digits that no North American number can have, such as a French number in national format.
            "06 12 34 56 78", "1145550199", "5141550199",
            // North American numbers whose area code or exchange starts with 0 or 1, or of the wrong length, even with +1.
            "+15140550199", "+10145550199", "+11145550199", "+15141550199", "+1514555019", "+151455501990", "+12345678",
            "+123456789012345", "15140550199", "514-055-0199", "+1 (514) 155-0199",
            // Non-ASCII digits.
            "٥١٤٥٥٥٠١٩٩"})
    void rejectsAnythingElse(String value) {
        assertThat(ContactNormalizer.phone(value)).isNull();
    }
}
