package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.SlotDeliveriesResponse;
import com.creneaulibre.backend.security.TokenService;
import com.creneaulibre.backend.service.SlotDeliveryService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated clinic endpoint; the clinic is always taken from the caller's JWT. */
@RestController
@RequestMapping("/api/slots")
public class SlotDeliveryController {

    private final SlotDeliveryService deliveries;

    public SlotDeliveryController(SlotDeliveryService deliveries) {
        this.deliveries = deliveries;
    }

    @GetMapping("/{slotId}/deliveries")
    public SlotDeliveriesResponse list(@AuthenticationPrincipal Jwt jwt, @PathVariable Long slotId) {
        return deliveries.listForSlot(TokenService.clinicId(jwt), slotId);
    }
}
