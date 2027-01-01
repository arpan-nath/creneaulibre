package com.creneaulibre.backend.domain;

/** Who recorded the consent of the patient. */
public enum ConsentSource {
    /** The patients themselves, on the public form. */
    PATIENT_FORM,
    /** A user of the clinic, who attests that the patient agreed. */
    CLINIC_ATTESTED
}
