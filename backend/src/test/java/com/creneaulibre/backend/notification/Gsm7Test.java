package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.domain.ConsentTexts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class Gsm7Test {

    @ParameterizedTest
    @ValueSource(strings = {"é", "è", "à", "ù", "ì", "ò", "É", "Ç", "ä", "ö", "ü", "ñ", "@", "_", "\n", "'", "€", "[", "~"})
    void acceptsTheCharactersOfBothTables(String character) {
        assertThat(Gsm7.isEncodable("Abc 123 " + character)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"«", "»", "ê", "â", "ç", "î", "ô", "û", "ë", "ï", "œ", "È", "À", "Ê", "’", "–", "…", "`",
            "\t", "\u00a0", "\u202f", "e\u0301", "😀"})
    void rejectsTheOthers(String character) {
        assertThat(Gsm7.isEncodable("Abc 123 " + character)).isFalse();
    }

    @Test
    void namesTheUnsupportedCharacters() {
        assertThat(Gsm7.unsupported("« Fête à la forêt »")).isEqualTo("«ê»");
    }

    /** 128 positions, of which one is the escape character. */
    @Test
    void theTablesAreComplete() {
        assertThat(Gsm7.BASIC.chars().distinct().count()).isEqualTo(127).isEqualTo(Gsm7.BASIC.length());
        assertThat(Gsm7.EXTENSION.chars().distinct().count()).isEqualTo(10).isEqualTo(Gsm7.EXTENSION.length());
    }

    @Test
    void theStopNoticesFit() {
        assertThat(Gsm7.unsupported(ConsentTexts.SMS_STOP_NOTICE_FR)).isEmpty();
        assertThat(Gsm7.unsupported(ConsentTexts.SMS_STOP_NOTICE_EN)).isEmpty();
    }
}
