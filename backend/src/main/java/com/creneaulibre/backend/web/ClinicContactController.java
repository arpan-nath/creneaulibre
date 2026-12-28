package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.ClinicContactResponse;
import com.creneaulibre.backend.dto.UpdateClinicContactRequest;
import com.creneaulibre.backend.service.ClinicContactService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Reserved to the OWNER of {clinicId}, which SecurityConfig checks beforehand. */
@RestController
@RequestMapping("/api/clinics/{clinicId}/contact")
public class ClinicContactController {

    private final ClinicContactService contacts;

    public ClinicContactController(ClinicContactService contacts) {
        this.contacts = contacts;
    }

    @PatchMapping
    public ClinicContactResponse update(@PathVariable Long clinicId,
            @Valid @RequestBody UpdateClinicContactRequest request) {
        return contacts.update(clinicId, request);
    }
}
