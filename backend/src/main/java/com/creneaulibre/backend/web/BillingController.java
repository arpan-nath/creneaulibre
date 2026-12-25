package com.creneaulibre.backend.web;

import com.creneaulibre.backend.billing.BillingService;
import com.creneaulibre.backend.dto.BillingResponse;
import com.creneaulibre.backend.dto.CheckoutRequest;
import com.creneaulibre.backend.dto.CheckoutResponse;
import com.creneaulibre.backend.dto.PortalResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Access to {clinicId} is checked beforehand, by SecurityConfig. */
@RestController
@RequestMapping("/api/clinics/{clinicId}/billing")
public class BillingController {

    private final BillingService billing;

    public BillingController(BillingService billing) {
        this.billing = billing;
    }

    @GetMapping
    public BillingResponse get(@PathVariable Long clinicId) {
        return billing.get(clinicId);
    }

    @PostMapping("/checkout")
    public CheckoutResponse checkout(@PathVariable Long clinicId, @Valid @RequestBody CheckoutRequest request) {
        return billing.checkout(clinicId, request.subscriptionPlan());
    }

    @PostMapping("/portal")
    public PortalResponse portal(@PathVariable Long clinicId) {
        return billing.portal(clinicId);
    }
}
