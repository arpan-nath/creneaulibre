package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.ClaimOfferResponse;
import com.creneaulibre.backend.dto.PublicOfferResponse;
import com.creneaulibre.backend.service.PublicOfferService;
import com.creneaulibre.backend.service.SlotClaimService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Sans authentification : le token du lien envoyé au patient fait office de secret. */
@RestController
@RequestMapping("/api/public/offers/{token}")
public class PublicOfferController {

    private final PublicOfferService offers;
    private final SlotClaimService claims;

    public PublicOfferController(PublicOfferService offers, SlotClaimService claims) {
        this.offers = offers;
        this.claims = claims;
    }

    @GetMapping
    public PublicOfferResponse get(@PathVariable String token) {
        return offers.get(token);
    }

    @PostMapping("/claim")
    public ClaimOfferResponse claim(@PathVariable String token) {
        return ClaimOfferResponse.from(claims.claim(token));
    }
}
