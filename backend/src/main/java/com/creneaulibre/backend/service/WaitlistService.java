package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.dto.CreateWaitlistEntryRequest;
import com.creneaulibre.backend.dto.WaitlistEntryDto;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WaitlistService {

    private final ServiceRepository services;
    private final WaitlistEntryRepository entries;

    public WaitlistService(ServiceRepository services, WaitlistEntryRepository entries) {
        this.services = services;
        this.entries = entries;
    }

    @Transactional(readOnly = true)
    public List<WaitlistEntryDto> list(Long clinicId) {
        return entries.findByClinicIdOrderByCreatedAtAscIdAsc(clinicId).stream()
                .map(WaitlistEntryDto::from)
                .toList();
    }

    @Transactional
    public WaitlistEntryDto create(Long clinicId, CreateWaitlistEntryRequest request) {
        var service = services.findByIdAndClinicId(request.serviceId(), clinicId)
                .orElseThrow(ApiException::serviceNotFound);
        return WaitlistEntryDto.from(entries.save(new WaitlistEntry(
                service.getClinic(),
                service,
                request.patientName(),
                request.patientEmail(),
                request.patientPhone(),
                request.notifyChannel())));
    }
}
