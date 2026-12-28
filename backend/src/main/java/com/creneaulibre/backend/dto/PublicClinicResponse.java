package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.Service;
import java.util.List;

public record PublicClinicResponse(String clinicName, String clinicSlug, String address, String phone,
        List<PublicService> services) {

    public record PublicService(Long id, String name, int durationMinutes) {
    }

    public static PublicClinicResponse from(Clinic clinic, List<Service> services) {
        return new PublicClinicResponse(clinic.getName(), clinic.getSlug(), clinic.getAddress(), clinic.getPhone(),
                services.stream()
                        .map(service -> new PublicService(
                                service.getId(), service.getName(), service.getDurationMinutes()))
                        .toList());
    }
}
