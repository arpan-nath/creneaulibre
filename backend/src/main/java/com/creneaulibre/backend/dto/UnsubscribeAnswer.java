package com.creneaulibre.backend.dto;

/** Answer of the unsubscribe link: what is known for certain (200), or an unsubscription that still waits (202). */
public sealed interface UnsubscribeAnswer permits UnsubscribeResponse, UnsubscribeRecordedResponse {
}
