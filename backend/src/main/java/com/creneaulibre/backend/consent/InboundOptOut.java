package com.creneaulibre.backend.consent;

import com.creneaulibre.backend.domain.ContactChannel;
import java.time.Instant;

/**
 * A row of inbound_opt_outs, claimed in order to be applied.
 *
 * @param contactKey canonical form of the contact, never to be logged; null if the entry has no valid email
 * @param clinicId only for an email
 * @param entryId the entry of an unsubscribe link, or whose SMS received the error 21610; null for a reply
 * @param claimedUntil also identifies the claim; null if the row was only read
 */
public record InboundOptOut(long id, Type type, String contactKey, Long clinicId, Long entryId, Instant receivedAt,
        Instant claimedUntil) {

    public enum Type {
        /** Reply of the patient, forwarded by Twilio. */
        STOP(ContactChannel.SMS, OptOutSource.TWILIO_WEBHOOK),
        /** Same, to receive the messages again. */
        START(ContactChannel.SMS, OptOutSource.TWILIO_WEBHOOK),
        /** Twilio refused a message, because it already knew the opt-out. */
        CARRIER_21610(ContactChannel.SMS, OptOutSource.TWILIO_21610),
        /** Link of an email. */
        UNSUBSCRIBE(ContactChannel.EMAIL, OptOutSource.PUBLIC_UNSUBSCRIBE),
        /**
         * A type that this version does not know. Only read: the row is kept for inspection and blocks its contact, in its
         * clinic for an email, in all of them for a phone or without a clinic.
         */
        UNKNOWN(ContactChannel.SMS, null);

        /** Without the value in an exception: it could be anything, even personal data. */
        public static Type of(String value) {
            for (Type type : values()) {
                if (type != UNKNOWN && type.name().equals(value)) {
                    return type;
                }
            }
            return UNKNOWN;
        }

        private final ContactChannel channel;
        private final OptOutSource source;

        Type(ContactChannel channel, OptOutSource source) {
            this.channel = channel;
            this.source = source;
        }

        public ContactChannel channel() {
            return channel;
        }

        OptOutSource source() {
            return source;
        }
    }

    /** From the contact, since an unknown type does not tell. Only an email can be missing. */
    public boolean isAboutEmail() {
        return contactKey == null || contactKey.contains("@");
    }

    /** Without the contact: it could end in a log or in the message of an exception. */
    @Override
    public String toString() {
        return "InboundOptOut[id=" + id + ", type=" + type + "]";
    }
}
