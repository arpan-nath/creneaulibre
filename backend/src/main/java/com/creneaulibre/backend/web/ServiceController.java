package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.CreateServiceRequest;
import com.creneaulibre.backend.dto.ServiceDto;
import com.creneaulibre.backend.service.ServiceCatalogService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** L'accès à {clinicId} est contrôlé en amont, par SecurityConfig. */
@RestController
@RequestMapping("/api/clinics/{clinicId}/services")
public class ServiceController {

    private final ServiceCatalogService services;

    public ServiceController(ServiceCatalogService services) {
        this.services = services;
    }

    @GetMapping
    public List<ServiceDto> list(@PathVariable Long clinicId) {
        return services.list(clinicId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ServiceDto create(@PathVariable Long clinicId, @Valid @RequestBody CreateServiceRequest request) {
        return services.create(clinicId, request);
    }

    /** Replaces the whole service, under the same rules as its creation. */
    @PutMapping("/{serviceId}")
    public ServiceDto update(@PathVariable Long clinicId, @PathVariable Long serviceId,
            @Valid @RequestBody CreateServiceRequest request) {
        return services.update(clinicId, serviceId, request);
    }
}
