package com.creneaulibre.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SlugsTest {

    @ParameterizedTest
    @CsvSource({
            "Clinique Rosemont, clinique-rosemont",
            "'  L''Été -- Cœur & Santé! ', l-ete-coeur-sante",
            "Clinique 24/7, clinique-24-7"})
    void derivesTheSlugFromTheName(String name, String slug) {
        assertThat(Slugs.from(name)).isEqualTo(slug);
    }

    @Test
    void fitsTheColumn() {
        assertThat(Slugs.from("a".repeat(99) + " " + "b".repeat(50))).isEqualTo("a".repeat(99));
    }

    @Test
    void namesWithoutLatinCharactersDoNotCollide() {
        assertThat(Slugs.from("诊所")).matches("clinique-[0-9a-f]{8}").isNotEqualTo(Slugs.from("诊所"));
    }
}
