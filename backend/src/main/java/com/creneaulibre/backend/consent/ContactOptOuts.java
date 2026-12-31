package com.creneaulibre.backend.consent;

import com.creneaulibre.backend.domain.AuditAction;
import com.creneaulibre.backend.domain.AuditEntityType;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.ContactNormalizer;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository.IdentifiedContact;
import com.creneaulibre.backend.service.AuditService;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Opt-outs of the patients. They are about a phone number or an email, whatever its spelling, not about an entry:
 * <ul>
 * <li>an SMS opt-out applies to all the clinics, because they share the Twilio number that receives the STOP;
 * <li>an email one only applies to the clinic that sent the email with the link.
 * </ul>
 * A clinic must not learn that a patient replied STOP to another one. Such an opt-out is therefore never written on its
 * new entries nor returned to it: only {@link #isOptedOut}, called right before sending, takes it into account.
 *
 * <p>The database only narrows down the candidates: contacts are compared in their canonical form, in Java, since those
 * stored before v1.4 or typed by a clinic are not in that form.
 */
@Component
public class ContactOptOuts {

    private static final int MAX_ATTEMPTS = 5;

    private final WaitlistEntryRepository entries;
    private final AuditService audit;
    private final Clock clock;
    private final TransactionTemplate newTransaction;

    public ContactOptOuts(WaitlistEntryRepository entries, AuditService audit, Clock clock,
            PlatformTransactionManager transactionManager) {
        this.entries = entries;
        this.audit = audit;
        this.clock = clock;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.newTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /**
     * Whether this clinic must not send anything to this contact: always checked right before sending. The result must
     * not be shown to the clinic, since the opt-out may come from another one.
     *
     * @return false if the contact is missing or invalid; the caller must refuse such a contact by itself
     */
    public boolean isOptedOut(ContactChannel channel, Long clinicId, String contact) {
        return optedOutEntries(channel, clinicId, contact).findAny().isPresent();
    }

    /** Same as {@link #isOptedOut}, but only from the entries of this clinic, which may know the result. */
    public boolean isOptedOutInClinic(ContactChannel channel, Long clinicId, String contact) {
        return optedOutEntries(channel, clinicId, contact).anyMatch(found -> found.clinicId().equals(clinicId));
    }

    /** Copies the earlier opt-outs of its contacts, in the same clinic only, to a new entry. */
    public void applyTo(WaitlistEntry entry, Instant now) {
        for (ContactChannel channel : ContactChannel.values()) {
            if (isOptedOutInClinic(channel, entry.getClinic().getId(), entry.contact(channel))) {
                entry.optOut(channel, now);
            }
        }
    }

    /**
     * Opts out all the entries of a phone number, in all the clinics. Committed on return, in its own transaction.
     *
     * @return the number of entries that were not opted out yet
     */
    public int optOutSms(String phone, OptOutSource source) {
        Instant now = clock.instant();
        AuditAction action = source == OptOutSource.TWILIO_21610
                ? AuditAction.WAITLIST_SMS_CARRIER_OPT_OUT_21610 : AuditAction.WAITLIST_SMS_OPTED_OUT;
        return update(idsOfPhone(phone), entry -> entry.optOut(ContactChannel.SMS, now),
                action, ContactChannel.SMS, source);
    }

    /**
     * Cancels the SMS opt-out of all the entries of a phone number, at the request of its owner only.
     *
     * @return the number of entries that were opted out
     */
    public int optInSms(String phone, OptOutSource source) {
        return update(idsOfPhone(phone), WaitlistEntry::clearSmsOptOut,
                AuditAction.WAITLIST_SMS_OPTED_IN, ContactChannel.SMS, source);
    }

    /** Unsubscribes the email of an entry from its clinic only; just this entry if it has no valid email. */
    public void unsubscribeEmailOf(Long entryId, Long clinicId, String email) {
        Instant now = clock.instant();
        Set<Long> ids = new TreeSet<>(Set.of(entryId));
        String normalized = ContactNormalizer.email(email);
        if (normalized != null) {
            matching(ContactChannel.EMAIL, normalized, entries.findEmails(clinicId, normalized))
                    .forEach(found -> ids.add(found.id()));
        }
        update(ids, entry -> entry.optOut(ContactChannel.EMAIL, now),
                AuditAction.WAITLIST_EMAIL_UNSUBSCRIBED, ContactChannel.EMAIL, OptOutSource.PUBLIC_UNSUBSCRIBE);
    }

    private Stream<IdentifiedContact> optedOutEntries(ContactChannel channel, Long clinicId, String contact) {
        String normalized = ContactNormalizer.normalize(channel, contact);
        return normalized == null ? Stream.empty() : matching(channel, normalized, switch (channel) {
            case SMS -> entries.findOptedOutPhones(digitsOf(normalized));
            case EMAIL -> entries.findUnsubscribedEmails(clinicId, normalized);
        });
    }

    private Set<Long> idsOfPhone(String phone) {
        Set<Long> ids = new TreeSet<>();
        String normalized = ContactNormalizer.phone(phone);
        if (normalized != null) {
            matching(ContactChannel.SMS, normalized, entries.findPhones(digitsOf(normalized)))
                    .forEach(found -> ids.add(found.id()));
        }
        return ids;
    }

    /**
     * Locks the entries like the claims and the cancellations do, so that none of them is overwritten. Retried if the
     * database gives up: Twilio does not repeat its requests, and the opt-out would be lost.
     *
     * @param change returns whether the entry changed; only then is it recorded in the audit log of its clinic
     * @return the number of entries that changed
     */
    private int update(Collection<Long> ids, Predicate<WaitlistEntry> change, AuditAction action,
            ContactChannel channel, OptOutSource source) {
        if (ids.isEmpty()) {
            return 0;
        }
        for (int attempt = 1; ; attempt++) {
            try {
                return newTransaction.execute(status -> {
                    List<WaitlistEntry> changed = entries.findAllByIdForUpdate(ids).stream().filter(change).toList();
                    // No actor, even if somebody is signed in: the author is the patient.
                    changed.forEach(entry -> audit.recordAs(null, entry.getClinic().getId(), action,
                            AuditEntityType.WAITLIST_ENTRY, entry.getId(),
                            Map.of("source", source, "channel", channel)));
                    return changed.size();
                });
            } catch (ConcurrencyFailureException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    private static Stream<IdentifiedContact> matching(
            ContactChannel channel, String normalized, List<IdentifiedContact> candidates) {
        return candidates.stream().filter(found -> normalized.equals(ContactNormalizer.normalize(channel, found.contact())));
    }

    /** Digits of an E.164 number, with and without the North American prefix. */
    private static List<String> digitsOf(String phone) {
        String digits = phone.substring(1);
        return digits.startsWith("1") ? List.of(digits, digits.substring(1)) : List.of(digits);
    }
}
