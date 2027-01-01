package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.ContactNormalizer;

/** Refuses the contacts that cannot be normalized, with INVALID_CONTACT. A blank one is a missing one. */
final class ContactValidation {

    private ContactValidation() {
    }

    /** The phone is checked first. */
    static void requireValid(String email, String phone) {
        requireValid(ContactChannel.SMS, phone);
        requireValid(ContactChannel.EMAIL, email);
    }

    static void requireValid(ContactChannel channel, String contact) {
        if (contact != null && !contact.isBlank() && ContactNormalizer.normalize(channel, contact) == null) {
            throw ApiException.invalidContact(channel);
        }
    }
}
