package com.creneaulibre.backend.web;

import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.dto.CancelPreviewResponse;
import com.creneaulibre.backend.dto.CancelSlotResponse;
import com.creneaulibre.backend.dto.CreateSlotRequest;
import com.creneaulibre.backend.dto.SlotDto;
import com.creneaulibre.backend.dto.SlotOfferDto;
import com.creneaulibre.backend.service.SlotService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** L'accès à {clinicId} est contrôlé en amont, par SecurityConfig. */
@RestController
@RequestMapping("/api/clinics/{clinicId}/slots")
public class SlotController {

    private final SlotService slots;

    public SlotController(SlotService slots) {
        this.slots = slots;
    }

    @GetMapping
    public List<SlotDto> list(@PathVariable Long clinicId, @RequestParam(required = false) SlotStatus status) {
        return slots.list(clinicId, status);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SlotDto create(@PathVariable Long clinicId, @Valid @RequestBody CreateSlotRequest request) {
        return slots.create(clinicId, request);
    }

    @GetMapping("/{slotId}/offers")
    public List<SlotOfferDto> listOffers(@PathVariable Long clinicId, @PathVariable Long slotId) {
        return slots.listOffers(clinicId, slotId);
    }

    @GetMapping("/{slotId}/cancel-preview")
    public CancelPreviewResponse previewCancel(@PathVariable Long clinicId, @PathVariable Long slotId) {
        return slots.previewCancel(clinicId, slotId);
    }

    @PostMapping("/{slotId}/cancel")
    public CancelSlotResponse cancel(@PathVariable Long clinicId, @PathVariable Long slotId) {
        return slots.cancel(clinicId, slotId);
    }
}
