package com.creneaulibre.backend.consent;

import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.ContactNormalizer;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository.IdentifiedContact;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Opt-outs of the patients. They are about a phone number or an email, whatever its spelling, and therefore apply to
 * all its waitlist entries, in all the clinics.
 *
 * <p>The database only narrows down the candidates: contacts are compared in their canonical form, in Java, since those
 * stored before v1.4 or typed by a clinic are not in that form.
 */
@Component
public class ContactOptOuts {

    private static final int MAX_ATTEMPTS = 5;

    private final WaitlistEntryRepository entries;
    private final Clock clock;
    private final TransactionTemplate newTransaction;

    public ContactOptOuts(WaitlistEntryRepository entries, Clock clock,
            PlatformTransactionManager transactionManager) {
        this.entries = entries;
        this.clock = clock;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.newTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** Whether any entry of this contact is opted out; false if the contact is missing or unusable. */
    public boolean isOptedOut(ContactChannel channel, String contact) {
        String normalized = normalize(channel, contact);
        return normalized != null && matching(channel, normalized, switch (channel) {
            case SMS -> entries.findOptedOutPhones(digitsOf(normalized));
            case EMAIL -> entries.findUnsubscribedEmails(normalized);
        }).findAny().isPresent();
    }

    /** Copies the earlier opt-outs of its contacts to a new entry. */
    public void applyTo(WaitlistEntry entry, Instant now) {
        for (ContactChannel channel : ContactChannel.values()) {
            if (isOptedOut(channel, entry.contact(channel))) {
                entry.optOut(channel, now);
            }
        }
    }

    /** Opts out all the entries of a contact. Committed on return, in its own transaction. */
    public void optOut(ContactChannel channel, String contact) {
        Instant now = clock.instant();
        update(idsOf(channel, contact), entry -> entry.optOut(channel, now));
    }

    /** Same as {@link #optOut(ContactChannel, String)}, and also opts out that entry if it has no usable email. */
    public void unsubscribeEmailOf(Long entryId, String email) {
        Instant now = clock.instant();
        Set<Long> ids = idsOf(ContactChannel.EMAIL, email);
        ids.add(entryId);
        update(ids, entry -> entry.optOut(ContactChannel.EMAIL, now));
    }

    /** Cancels the SMS opt-out of all the entries of a phone number, at the request of its owner only. */
    public void optInSms(String phone) {
        update(idsOf(ContactChannel.SMS, phone), WaitlistEntry::clearSmsOptOut);
    }

    private Set<Long> idsOf(ContactChannel channel, String contact) {
        Set<Long> ids = new TreeSet<>();
        String normalized = normalize(channel, contact);
        if (normalized != null) {
            matching(channel, normalized, switch (channel) {
                case SMS -> entries.findPhones(digitsOf(normalized));
                case EMAIL -> entries.findEmails(normalized);
            }).forEach(found -> ids.add(found.id()));
        }
        return ids;
    }

    /**
     * Locks the entries like the claims and the cancellations do, so that none of them is overwritten. Retried if the
     * database gives up: Twilio does not repeat its requests, and the opt-out would be lost.
     */
    private void update(Collection<Long> ids, Consumer<WaitlistEntry> change) {
        if (ids.isEmpty()) {
            return;
        }
        for (int attempt = 1; ; attempt++) {
            try {
                newTransaction.executeWithoutResult(status -> entries.findAllByIdForUpdate(ids).forEach(change));
                return;
            } catch (ConcurrencyFailureException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    private static Stream<IdentifiedContact> matching(
            ContactChannel channel, String normalized, List<IdentifiedContact> candidates) {
        return candidates.stream().filter(found -> normalized.equals(normalize(channel, found.contact())));
    }

    private static String normalize(ContactChannel channel, String contact) {
        return switch (channel) {
            case SMS -> ContactNormalizer.phone(contact);
            case EMAIL -> ContactNormalizer.email(contact);
        };
    }

    /** Digits of an E.164 number, with and without the North American prefix. */
    private static List<String> digitsOf(String phone) {
        String digits = phone.substring(1);
        return digits.startsWith("1") ? List.of(digits, digits.substring(1)) : List.of(digits);
    }
}
