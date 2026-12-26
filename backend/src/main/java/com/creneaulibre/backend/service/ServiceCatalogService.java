package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.AuditAction;
import com.creneaulibre.backend.domain.AuditEntityType;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.dto.CreateServiceRequest;
import com.creneaulibre.backend.dto.ServiceDto;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Services (types de rendez-vous) offerts par une clinique. */
@Service
public class ServiceCatalogService {

    private final ClinicRepository clinics;
    private final ServiceRepository services;
    private final AuditService audit;

    public ServiceCatalogService(ClinicRepository clinics, ServiceRepository services, AuditService audit) {
        this.clinics = clinics;
        this.services = services;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<ServiceDto> list(Long clinicId) {
        return services.findByClinicIdOrderById(clinicId).stream().map(ServiceDto::from).toList();
    }

    @Transactional
    public ServiceDto create(Long clinicId, CreateServiceRequest request) {
        Clinic clinic = clinics.findById(clinicId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "CLINIC_NOT_FOUND", "Clinique introuvable."));
        var service = services.save(new com.creneaulibre.backend.domain.Service(
                clinic, request.name(), request.durationMinutes(), request.priceCents()));
        // Not Map.of, which refuses the null of an unknown price.
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("serviceName", service.getName());
        metadata.put("durationMinutes", service.getDurationMinutes());
        metadata.put("priceCents", service.getPriceCents());
        audit.record(clinicId, AuditAction.SERVICE_CREATED, AuditEntityType.SERVICE, service.getId(), metadata);
        return ServiceDto.from(service);
    }

    /**
     * Replaces the name, the duration and the price; a missing price removes it. The lock gives the audit log the exact
     * previous values, even with simultaneous updates. A price change has its own log, SERVICE_PRICE_CHANGED; the other
     * fields share SERVICE_UPDATED. Each is recorded only if something changed.
     */
    @Transactional
    public ServiceDto update(Long clinicId, Long serviceId, CreateServiceRequest request) {
        var service = services.findByIdAndClinicIdForUpdate(serviceId, clinicId)
                .orElseThrow(ApiException::serviceNotFound);
        Map<String, Object> changes = new LinkedHashMap<>();
        putChange(changes, "Name", service.getName(), request.name());
        putChange(changes, "DurationMinutes", service.getDurationMinutes(), request.durationMinutes());
        Map<String, Object> price = new LinkedHashMap<>();
        putChange(price, "PriceCents", service.getPriceCents(), request.priceCents());

        service.update(request.name(), request.durationMinutes(), request.priceCents());
        if (!changes.isEmpty()) {
            changes.put("serviceName", service.getName());
            audit.record(clinicId, AuditAction.SERVICE_UPDATED, AuditEntityType.SERVICE, serviceId, changes);
        }
        if (!price.isEmpty()) {
            price.put("serviceName", service.getName());
            audit.record(clinicId, AuditAction.SERVICE_PRICE_CHANGED, AuditEntityType.SERVICE, serviceId, price);
        }
        return ServiceDto.from(service);
    }

    /** Adds "old" and "new" values, only if they differ. */
    private static void putChange(Map<String, Object> changes, String field, Object before, Object after) {
        if (!Objects.equals(before, after)) {
            changes.put("old" + field, before);
            changes.put("new" + field, after);
        }
    }
}
