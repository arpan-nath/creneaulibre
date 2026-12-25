package com.creneaulibre.backend.web;

import com.creneaulibre.backend.calendar.CalendarService;
import com.creneaulibre.backend.dto.CalendarResponse;
import com.creneaulibre.backend.dto.ImportIcsRequest;
import com.creneaulibre.backend.dto.ImportIcsResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Access to {clinicId}, and the OWNER role for rotate-token, are checked beforehand by SecurityConfig. */
@RestController
@RequestMapping("/api/clinics/{clinicId}/calendar")
public class CalendarController {

    private final CalendarService calendar;

    public CalendarController(CalendarService calendar) {
        this.calendar = calendar;
    }

    @GetMapping
    public CalendarResponse get(@PathVariable Long clinicId) {
        return calendar.get(clinicId);
    }

    @PostMapping("/rotate-token")
    public CalendarResponse rotateToken(@PathVariable Long clinicId) {
        return calendar.rotateToken(clinicId);
    }

    @PostMapping("/import-ics")
    public ImportIcsResponse importIcs(@PathVariable Long clinicId, @Valid @RequestBody ImportIcsRequest request) {
        return calendar.importIcs(clinicId, request);
    }
}
