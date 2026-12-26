package com.creneaulibre.backend.web;

import com.creneaulibre.backend.calendar.CalendarService;
import com.creneaulibre.backend.dto.ClaimOfferResponse;
import com.creneaulibre.backend.dto.PublicOfferResponse;
import com.creneaulibre.backend.service.PublicOfferService;
import com.creneaulibre.backend.service.SlotClaimService;
import java.nio.charset.StandardCharsets;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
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
    private final CalendarService calendar;

    public PublicOfferController(PublicOfferService offers, SlotClaimService claims, CalendarService calendar) {
        this.offers = offers;
        this.claims = claims;
        this.calendar = calendar;
    }

    @GetMapping
    public PublicOfferResponse get(@PathVariable String token) {
        return offers.get(token);
    }

    @PostMapping("/claim")
    public ClaimOfferResponse claim(@PathVariable String token) {
        return ClaimOfferResponse.from(claims.claim(token));
    }

    /** As in {@link PublicCalendarController}, no media type is declared: no Accept header can cause a 406. */
    @GetMapping("/calendar.ics")
    public ResponseEntity<byte[]> appointment(@PathVariable String token) {
        return ResponseEntity.ok()
                .contentType(PublicCalendarController.TEXT_CALENDAR)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"creneaulibre-rdv.ics\"")
                .body(calendar.claimedAppointment(token).getBytes(StandardCharsets.UTF_8));
    }
}
