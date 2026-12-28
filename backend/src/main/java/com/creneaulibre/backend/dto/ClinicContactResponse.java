package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.Clinic;

/** @param address null, like the phone, when the clinic has not provided it */
public record ClinicContactResponse(Long clinicId, String address, String phone) {

    public static ClinicContactResponse from(Clinic clinic) {
        return new ClinicContactResponse(clinic.getId(), clinic.getAddress(), clinic.getPhone());
    }
}
