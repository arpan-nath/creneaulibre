package com.creneaulibre.backend.dto;

/** Public answer: no personal data of the patient. */
public record UnsubscribeResponse(String clinicName, boolean emailUnsubscribed) implements UnsubscribeAnswer {
}
