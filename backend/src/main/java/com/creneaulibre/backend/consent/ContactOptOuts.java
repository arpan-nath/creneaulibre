package com.creneaulibre.backend.consent;

import com.creneaulibre.backend.domain.AuditAction;
import com.creneaulibre.backend.domain.AuditEntityType;
import com.creneaulibre.backend.domain.ChannelConsentStatus;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.ContactNormalizer;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.dto.WaitlistEntryDto;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository.IdentifiedContact;
import com.creneaulibre.backend.repository.WaitlistEntryRepository.SmsOptOut;
import com.creneaulibre.backend.service.AuditService;
import java.sql.PreparedStatement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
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
 * A clinic must not learn that a patient replied STOP to another one. Only the clinic that sent the last SMS, or whose
 * SMS received the error 21610, sees OPTED_OUT and gets an audit event; every other clinic sees UNAVAILABLE.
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
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;

    public ContactOptOuts(WaitlistEntryRepository entries, AuditService audit, Clock clock,
            PlatformTransactionManager transactionManager, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.namedJdbc = new NamedParameterJdbcTemplate(jdbc);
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
        String normalized = ContactNormalizer.normalize(channel, contact);
        if (normalized == null) {
            return false;
        }
        if (channel == ContactChannel.SMS) {
            return entries.findSmsOptOuts(digitsOf(normalized)).stream()
                    .anyMatch(found -> found.clinicId().equals(clinicId) && !found.hidden()
                            && normalized.equals(ContactNormalizer.phone(found.phone())));
        }
        return optedOutEntries(channel, clinicId, contact).anyMatch(found -> found.clinicId().equals(clinicId));
    }

    /** Status that the clinic of the entry may see, taking into account the opt-outs of every entry of its phone. */
    public ChannelConsentStatus visibleStatus(WaitlistEntry entry, ContactChannel channel) {
        ChannelConsentStatus own = entry.consentStatus(channel);
        if (channel == ContactChannel.EMAIL && own != ChannelConsentStatus.NOT_PROVIDED
                && isOptedOutInClinic(channel, entry.getClinic().getId(), entry.contact(channel))) {
            return ChannelConsentStatus.OPTED_OUT;
        }
        if (channel != ContactChannel.SMS || own == ChannelConsentStatus.NOT_PROVIDED
                || own == ChannelConsentStatus.OPTED_OUT) {
            return own;
        }
        String normalized = ContactNormalizer.phone(entry.getPatientPhone());
        if (normalized == null) {
            return own;
        }
        return combine(entry, own, entries.findSmsOptOuts(digitsOf(normalized)));
    }

    /** The same for a list of entries, with a single query. */
    public List<WaitlistEntryDto> toDtos(Collection<WaitlistEntry> list) {
        Map<Long, ChannelConsentStatus> statuses = smsStatuses(list);
        return list.stream().map(entry -> WaitlistEntryDto.from(entry, statuses.get(entry.getId()))).toList();
    }

    public WaitlistEntryDto toDto(WaitlistEntry entry) {
        return WaitlistEntryDto.from(entry, visibleStatus(entry, ContactChannel.SMS));
    }

    public Map<Long, ChannelConsentStatus> smsStatuses(Collection<WaitlistEntry> list) {
        Set<String> digits = new HashSet<>();
        for (WaitlistEntry entry : list) {
            String normalized = ContactNormalizer.phone(entry.getPatientPhone());
            if (normalized != null) {
                digits.addAll(digitsOf(normalized));
            }
        }
        Map<String, List<SmsOptOut>> byPhone = new HashMap<>();
        if (!digits.isEmpty()) {
            for (SmsOptOut found : entries.findSmsOptOuts(digits)) {
                String normalized = ContactNormalizer.phone(found.phone());
                if (normalized != null) {
                    byPhone.computeIfAbsent(normalized, key -> new java.util.ArrayList<>()).add(found);
                }
            }
        }
        Map<Long, ChannelConsentStatus> statuses = new HashMap<>();
        for (WaitlistEntry entry : list) {
            ChannelConsentStatus own = entry.consentStatus(ContactChannel.SMS);
            String normalized = ContactNormalizer.phone(entry.getPatientPhone());
            statuses.put(entry.getId(), own == ChannelConsentStatus.NOT_PROVIDED || normalized == null
                    ? own : combine(entry, own, byPhone.getOrDefault(normalized, List.of())));
        }
        return statuses;
    }

    private static ChannelConsentStatus combine(WaitlistEntry entry, ChannelConsentStatus own, List<SmsOptOut> found) {
        if (own == ChannelConsentStatus.OPTED_OUT) {
            return own;
        }
        String normalized = ContactNormalizer.phone(entry.getPatientPhone());
        List<SmsOptOut> same = found.stream()
                .filter(f -> normalized != null && normalized.equals(ContactNormalizer.phone(f.phone()))).toList();
        if (same.stream().anyMatch(f -> !f.hidden() && f.clinicId().equals(entry.getClinic().getId()))) {
            return ChannelConsentStatus.OPTED_OUT;
        }
        return same.isEmpty() ? own : ChannelConsentStatus.UNAVAILABLE;
    }

    /** Copies the earlier opt-outs of its contacts to a new entry, hidden where the clinic does not know them. */
    public void applyTo(WaitlistEntry entry, Instant now) {
        for (ContactChannel channel : ContactChannel.values()) {
            Long clinicId = entry.getClinic().getId();
            String contact = entry.contact(channel);
            if (isOptedOutInClinic(channel, clinicId, contact)) {
                entry.optOut(channel, now);
            } else if (channel == ContactChannel.SMS && isOptedOut(channel, clinicId, contact)) {
                entry.optOutSms(now, true);
            }
        }
    }

    /**
     * Remembers an SMS that the gate lets through, right before it is handed to the provider. The previous one of the
     * entry is kept, since {@link #undoSmsDispatch} may be called; the older ones are useless.
     *
     * @return the id of the dispatch
     */
    public long recordSmsDispatch(Long entryId) {
        return newTransaction.execute(status -> {
            Long previous = jdbc.queryForObject(
                    "SELECT MAX(id) FROM sms_dispatches WHERE waitlist_entry_id = ?", Long.class, entryId);
            if (previous != null) {
                jdbc.update("DELETE FROM sms_dispatches WHERE waitlist_entry_id = ? AND id < ?", entryId, previous);
            }
            GeneratedKeyHolder key = new GeneratedKeyHolder();
            LocalDateTime now = LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.SECONDS), ZoneOffset.UTC);
            jdbc.update(connection -> {
                PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO sms_dispatches (waitlist_entry_id, sent_at) VALUES (?, ?)", new String[] {"id"});
                insert.setLong(1, entryId);
                insert.setObject(2, now);
                return insert;
            }, key);
            return key.getKey().longValue();
        });
    }

    /** Forgets an SMS that certainly did not leave: a STOP then answers the one before it. */
    public void undoSmsDispatch(long dispatchId) {
        newTransaction.executeWithoutResult(
                status -> jdbc.update("DELETE FROM sms_dispatches WHERE id = ?", dispatchId));
    }

    /**
     * Opts out all the entries of a phone number, in all the clinics. Committed on return, in its own transaction.
     * The clinic of the last SMS sent to this number is the one that sees OPTED_OUT.
     *
     * @return the number of entries that were not opted out yet
     */
    public int optOutSms(String phone, OptOutSource source) {
        return optOutSms(phone, source, null);
    }

    /**
     * @param senderEntryId the entry whose SMS received the error 21610; null for a reply of the patient
     */
    public int optOutSms(String phone, OptOutSource source, Long senderEntryId) {
        Set<Long> ids = idsOfPhone(phone);
        if (ids.isEmpty()) {
            return 0;
        }
        Instant now = clock.instant();
        AuditAction action = source == OptOutSource.TWILIO_21610
                ? AuditAction.WAITLIST_SMS_CARRIER_OPT_OUT_21610 : AuditAction.WAITLIST_SMS_OPTED_OUT;
        return inNewTransaction(() -> {
            List<WaitlistEntry> locked = entries.findAllByIdForUpdate(ids);
            List<WaitlistEntry> known = locked.stream().filter(e -> e.getSmsOptedOutAt() != null).toList();
            Set<Long> attributed = new HashSet<>();
            if (!known.isEmpty()) {
                // A repeated opt-out keeps the clinic of the first one.
                known.stream().filter(e -> !e.isSmsOptOutHidden()).forEach(e -> attributed.add(e.getClinic().getId()));
            } else if (source == OptOutSource.TWILIO_21610) {
                if (senderEntryId != null) {
                    locked.stream().filter(e -> e.getId().equals(senderEntryId))
                            .forEach(e -> attributed.add(e.getClinic().getId()));
                }
            } else {
                List<Map<String, Object>> last = namedJdbc.queryForList("""
                        SELECT e.clinic_id AS clinic_id
                        FROM sms_dispatches d
                        JOIN waitlist_entries e ON e.id = d.waitlist_entry_id
                        JOIN clinics c ON c.id = e.clinic_id
                        WHERE e.id IN (:ids) AND c.is_demo = FALSE AND d.sent_at <= :now
                        ORDER BY d.id DESC
                        """, Map.of("ids", ids,
                        "now", LocalDateTime.ofInstant(now.truncatedTo(ChronoUnit.SECONDS), ZoneOffset.UTC)));
                if (!last.isEmpty()) {
                    attributed.add(((Number) last.get(0).get("clinic_id")).longValue());
                }
            }
            int changed = 0;
            for (WaitlistEntry entry : locked) {
                if (entry.getSmsOptedOutAt() != null) {
                    continue;
                }
                boolean hidden = !attributed.contains(entry.getClinic().getId());
                entry.optOutSms(now, hidden);
                changed++;
                if (!hidden) {
                    recordAudit(entry, action, ContactChannel.SMS, source);
                }
            }
            return changed;
        });
    }

    /**
     * Cancels the SMS opt-out of all the entries of a phone number, at the request of its owner only.
     *
     * @return the number of entries that were opted out
     */
    public int optInSms(String phone, OptOutSource source) {
        Set<Long> ids = idsOfPhone(phone);
        if (ids.isEmpty()) {
            return 0;
        }
        return inNewTransaction(() -> {
            int changed = 0;
            for (WaitlistEntry entry : entries.findAllByIdForUpdate(ids)) {
                boolean hidden = entry.isSmsOptOutHidden();
                if (entry.clearSmsOptOut()) {
                    changed++;
                    // The other clinics never learned of the opt-out: they get no audit event about its end either.
                    if (!hidden) {
                        recordAudit(entry, AuditAction.WAITLIST_SMS_OPTED_IN, ContactChannel.SMS, source);
                    }
                }
            }
            return changed;
        });
    }

    private void recordAudit(WaitlistEntry entry, AuditAction action, ContactChannel channel, OptOutSource source) {
        // No actor, even if somebody is signed in: the author is the patient.
        audit.recordAs(null, entry.getClinic().getId(), action, AuditEntityType.WAITLIST_ENTRY, entry.getId(),
                Map.of("source", source, "channel", channel));
    }

    private int inNewTransaction(java.util.function.Supplier<Integer> work) {
        for (int attempt = 1; ; attempt++) {
            try {
                return newTransaction.execute(status -> work.get());
            } catch (ConcurrencyFailureException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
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
