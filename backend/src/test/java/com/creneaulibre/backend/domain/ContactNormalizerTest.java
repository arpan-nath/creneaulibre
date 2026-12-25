package com.creneaulibre.backend.domain;

import static org.assertj.core.api.Assertions.assertThat;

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
            "+12345678,                +12345678",
            "+123456789012345,         +123456789012345"})
    void normalizesPhonesToE164(String value, String expected) {
        assertThat(ContactNormalizer.phone(value)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "", "  ", "( ) - .", "abc", "514 555-019a", "555-0199", "+1234567", "+1234567890123456", "+0123456789",
            "+", "++15145550199", "15145550199+", "25145550199", "0033612345678", "514555019", "+1/514/5550199",
            // Ten digits that no North American number can have, such as a French number in national format.
            "06 12 34 56 78", "1145550199", "5141550199",
            // Non-ASCII digits.
            "٥١٤٥٥٥٠١٩٩"})
    void rejectsAnythingElse(String value) {
        assertThat(ContactNormalizer.phone(value)).isNull();
    }
}
