package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.AuditAction;
import com.creneaulibre.backend.domain.AuditEntityType;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.dto.ClinicContactResponse;
import com.creneaulibre.backend.dto.UpdateClinicContactRequest;
import com.creneaulibre.backend.repository.ClinicRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Address and phone that a clinic shows to its patients. */
@Service
public class ClinicContactService {

    private final ClinicRepository clinics;
    private final AuditService audit;

    public ClinicContactService(ClinicRepository clinics, AuditService audit) {
        this.clinics = clinics;
        this.audit = audit;
    }

    /**
     * Changes only the fields present in the request. The lock keeps simultaneous updates of the clinic, such as those
     * of its subscription, from overwriting each other. Recorded only if something changed, and without the values.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ClinicContactResponse update(Long clinicId, UpdateClinicContactRequest request) {
        Clinic clinic = clinics.findByIdForUpdate(clinicId)
                .orElseThrow(() -> ApiException.notFound("Clinique introuvable."));
        String address = request.addressOr(clinic.getAddress());
        String phone = request.phoneOr(clinic.getPhone());
        List<String> changed = new ArrayList<>();
        if (!Objects.equals(address, clinic.getAddress())) {
            changed.add("address");
        }
        if (!Objects.equals(phone, clinic.getPhone())) {
            changed.add("phone");
        }

        clinic.updateContact(address, phone);
        if (!changed.isEmpty()) {
            audit.record(clinicId, AuditAction.CLINIC_CONTACT_UPDATED, AuditEntityType.CLINIC, clinicId, Map.of(
                    "addressSet", address != null,
                    "phoneSet", phone != null,
                    "fieldsChanged", changed));
        }
        return ClinicContactResponse.from(clinic);
    }
}
