package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.dto.CreateServiceRequest;
import com.creneaulibre.backend.dto.ServiceDto;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Services (types de rendez-vous) offerts par une clinique. */
@Service
public class ServiceCatalogService {

    private final ClinicRepository clinics;
    private final ServiceRepository services;

    public ServiceCatalogService(ClinicRepository clinics, ServiceRepository services) {
        this.clinics = clinics;
        this.services = services;
    }

    @Transactional(readOnly = true)
    public List<ServiceDto> list(Long clinicId) {
        return services.findByClinicIdOrderById(clinicId).stream().map(ServiceDto::from).toList();
    }

    @Transactional
    public ServiceDto create(Long clinicId, CreateServiceRequest request) {
        Clinic clinic = clinics.findById(clinicId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "CLINIC_NOT_FOUND", "Clinique introuvable."));
        return ServiceDto.from(services.save(new com.creneaulibre.backend.domain.Service(
                clinic, request.name(), request.durationMinutes(), request.priceCents())));
    }
}
