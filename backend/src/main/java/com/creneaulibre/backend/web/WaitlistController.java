package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.AttestConsentRequest;
import com.creneaulibre.backend.dto.CreateWaitlistEntryRequest;
import com.creneaulibre.backend.dto.WaitlistEntryDto;
import com.creneaulibre.backend.service.WaitlistService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** L'accès à {clinicId} est contrôlé en amont, par SecurityConfig. */
@RestController
@RequestMapping("/api/clinics/{clinicId}/waitlist")
public class WaitlistController {

    private final WaitlistService waitlist;

    public WaitlistController(WaitlistService waitlist) {
        this.waitlist = waitlist;
    }

    @GetMapping
    public List<WaitlistEntryDto> list(@PathVariable Long clinicId) {
        return waitlist.list(clinicId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WaitlistEntryDto create(
            @PathVariable Long clinicId, @Valid @RequestBody CreateWaitlistEntryRequest request) {
        return waitlist.create(clinicId, request);
    }

    @PostMapping("/{entryId}/consent")
    public WaitlistEntryDto attestConsent(@PathVariable Long clinicId, @PathVariable Long entryId,
            @Valid @RequestBody AttestConsentRequest request) {
        return waitlist.attestConsent(clinicId, entryId, request);
    }

    @PostMapping("/{entryId}/cancel")
    public WaitlistEntryDto cancel(@PathVariable Long clinicId, @PathVariable Long entryId) {
        return waitlist.cancel(clinicId, entryId);
    }
}
