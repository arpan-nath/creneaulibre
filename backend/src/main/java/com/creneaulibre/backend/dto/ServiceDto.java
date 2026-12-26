package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.Service;

public record ServiceDto(Long id, Long clinicId, String name, int durationMinutes, Integer priceCents) {

    public static ServiceDto from(Service service) {
        return new ServiceDto(
                service.getId(), service.getClinic().getId(), service.getName(), service.getDurationMinutes(),
                service.getPriceCents());
    }
}
