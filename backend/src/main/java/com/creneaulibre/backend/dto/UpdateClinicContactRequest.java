package com.creneaulibre.backend.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Partial update: a field absent from the JSON is left unchanged, while null or a blank text clears it. Not a record,
 * which could not tell an absent field from null: a setter is only called for the fields present in the JSON.
 */
public class UpdateClinicContactRequest {

    /** Same characters as {@link Character#isISOControl(char)}: line breaks, tabs, NUL, DEL... */
    private static final String NO_CONTROL_CHARACTER = "\\P{Cc}*";

    /** As received: trimming would hide the line breaks and the tabs at both ends. */
    @Pattern(regexp = NO_CONTROL_CHARACTER, message = "l'adresse ne doit pas contenir de caractère de contrôle")
    private String rawAddress;

    @Pattern(regexp = NO_CONTROL_CHARACTER, message = "le téléphone ne doit pas contenir de caractère de contrôle")
    private String rawPhone;

    @Size(max = 255, message = "l'adresse ne doit pas dépasser 255 caractères")
    private String address;

    @Size(max = 40, message = "le téléphone ne doit pas dépasser 40 caractères")
    private String phone;

    private boolean addressPresent;
    private boolean phonePresent;

    public void setAddress(String address) {
        this.rawAddress = address;
        this.address = InputText.blankToNull(address);
        this.addressPresent = true;
    }

    public void setPhone(String phone) {
        this.rawPhone = phone;
        this.phone = InputText.blankToNull(phone);
        this.phonePresent = true;
    }

    /** @return the new address, or the current one if the request leaves it unchanged */
    public String addressOr(String current) {
        return addressPresent ? address : current;
    }

    /** @return the new phone, or the current one if the request leaves it unchanged */
    public String phoneOr(String current) {
        return phonePresent ? phone : current;
    }
}
