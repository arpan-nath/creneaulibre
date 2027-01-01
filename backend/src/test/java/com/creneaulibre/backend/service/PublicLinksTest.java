package com.creneaulibre.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PublicLinksTest {

    @Test
    void buildsTheUnsubscribeLinks() {
        PublicLinks links = new PublicLinks("https://creneaulibre.ca/", "https://api.creneaulibre.ca/");

        assertThat(links.unsubscribeUrl("abc")).isEqualTo("https://creneaulibre.ca/unsubscribe/abc");
        assertThat(links.oneClickUnsubscribeUrl("abc"))
                .isEqualTo("https://api.creneaulibre.ca/api/public/unsubscribe/abc");
    }

    @Test
    void theOneClickLinkFallsBackToThePublicSite() {
        assertThat(new PublicLinks("https://creneaulibre.ca", " ").oneClickUnsubscribeUrl("abc"))
                .isEqualTo("https://creneaulibre.ca/api/public/unsubscribe/abc");
    }
}
