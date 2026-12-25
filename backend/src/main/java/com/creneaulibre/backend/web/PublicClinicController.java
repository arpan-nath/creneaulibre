package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.JoinWaitlistRequest;
import com.creneaulibre.backend.dto.JoinWaitlistResponse;
import com.creneaulibre.backend.dto.PublicClinicResponse;
import com.creneaulibre.backend.service.PublicWaitlistService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Sans authentification : formulaire d'inscription des patients à la liste d'attente. */
@RestController
@RequestMapping("/api/public/clinics/{slug}")
public class PublicClinicController {

    private final PublicWaitlistService waitlist;

    public PublicClinicController(PublicWaitlistService waitlist) {
        this.waitlist = waitlist;
    }

    @GetMapping
    public PublicClinicResponse get(@PathVariable String slug) {
        return waitlist.getClinic(slug);
    }

    @PostMapping("/waitlist")
    @ResponseStatus(HttpStatus.CREATED)
    public JoinWaitlistResponse join(@PathVariable String slug, @Valid @RequestBody JoinWaitlistRequest request) {
        return waitlist.join(slug, request);
    }
}
