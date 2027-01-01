package com.creneaulibre.backend.consent;

import com.creneaulibre.backend.config.WrappedErrors;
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
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientConnectionException;
import java.time.Clock;
import java.time.Duration;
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
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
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

    private static final Logger log = LoggerFactory.getLogger(ContactOptOuts.class);

    private static final int MAX_ATTEMPTS = 5;

    /**
     * How long an opt-out that gets no connection may be tried again. The last attempt starts before the end of it, and
     * waits for a connection twice at most (spring.datasource.hikari.connection-timeout): 8 + 2 x 3 seconds, below the 15
     * seconds of Twilio and of the frontend. ApplicationSettingsTest checks it.
     */
    public static final Duration CONNECTION_RETRY_WINDOW = Duration.ofSeconds(8);

    private static final Duration CONNECTION_RETRY_PAUSE = Duration.ofMillis(250);

    /** sent_at of an SMS that was not handed to the provider yet: after any STOP, which therefore cannot answer it. */
    private static final LocalDateTime NOT_SENT = LocalDateTime.of(9999, 1, 1, 0, 0);

    private final WaitlistEntryRepository entries;
    private final AuditService audit;
    private final Clock clock;
    private final TransactionTemplate newTransaction;
    private final PlatformTransactionManager transactionManager;
    private final DispatchConnections dispatchConnections;
    private final ContactSendLocks locks;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;

    public ContactOptOuts(WaitlistEntryRepository entries, AuditService audit, Clock clock,
            PlatformTransactionManager transactionManager, JdbcTemplate jdbc,
            DispatchConnections dispatchConnections, ContactSendLocks locks) {
        this.jdbc = jdbc;
        this.namedJdbc = new NamedParameterJdbcTemplate(jdbc);
        this.entries = entries;
        this.audit = audit;
        this.clock = clock;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.newTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.transactionManager = transactionManager;
        this.dispatchConnections = dispatchConnections;
        this.locks = locks;
    }

    /**
     * Runs a sending, from the check of the consent to the answer of the provider, while no opt-out of this contact can
     * be committed. Either the opt-out is committed before, and the check sees it, or it waits for the end of the work.
     *
     * <p>Only the lock of the contact is held (see {@link ContactSendLocks}), no slot, offer nor entry: a claim never waits
     * for a provider. The work must not lock any of them either.
     *
     * <p>The lock belongs to a transaction that only reads, and is always rolled back. The work reads in it, and so needs
     * no other connection of the pool: the opt-outs that wait for this lock could hold them all. For the same reason, what
     * the work commits goes through {@link DispatchConnections}. The work must never take this lock from another
     * connection, for example by opting out: it would wait for itself, which no database detects.
     *
     * @param entryId gives the clinic of an email
     * @param contact valid, whatever its spelling
     */
    public <T> T withoutConcurrentOptOut(ContactChannel channel, Long entryId, String contact, Supplier<T> work) {
        String normalized = ContactNormalizer.normalize(channel, contact);
        if (normalized == null) {
            throw new IllegalArgumentException("Invalid contact");
        }
        String lock = retriedOnConflict(() -> newTransaction.execute(status -> {
            // Without the entry, the check of the consent refuses the message.
            Long clinicId = channel == ContactChannel.EMAIL ? entries.findClinicId(entryId).orElse(null) : null;
            String hash = ContactSendLocks.hashOf(channel, clinicId, normalized);
            locks.createIfAbsent(hash);
            return hash;
        }));
        TransactionStatus held = transactionManager.getTransaction(newTransaction);
        try {
            locks.acquire(lock);
            return work.get();
        } finally {
            release(held);
        }
    }

    private void release(TransactionStatus locks) {
        try {
            transactionManager.rollback(locks);
        } catch (RuntimeException e) {
            // The connection is lost, and its locks with it. What became of the message matters more.
            log.warn("Transaction of a sending not rolled back: {}", e.getClass().getSimpleName());
        }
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
     * Prepares the record of an SMS, before {@link #withoutConcurrentOptOut}: because of its foreign key, an INSERT needs
     * a shared lock on the entry, for which MySQL can make it wait. Here, it holds nothing meanwhile; under the lock of the
     * contact, a STOP would wait as well. A STOP ignores the row until {@link #recordSmsDispatch}.
     *
     * @return the id of the dispatch; null if the entry does not exist
     */
    public Long reserveSmsDispatch(Long entryId) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement insert = connection.prepareStatement("INSERT INTO sms_dispatches "
                    + "(waitlist_entry_id, sent_at) SELECT id, ? FROM waitlist_entries WHERE id = ?", new String[] {"id"});
            insert.setObject(1, NOT_SENT);
            insert.setLong(2, entryId);
            return insert;
        }, key);
        return key.getKeyList().isEmpty() ? null : key.getKey().longValue();
    }

    /**
     * Records an SMS that the gate lets through, right before it is handed to the provider. To be called in
     * {@link #withoutConcurrentOptOut}. Committed on return: the application may stop during the call. The earlier ones
     * are kept, since nobody knows yet whether this one will leave.
     */
    public void recordSmsDispatch(Long dispatchId) {
        int recorded = changeDispatches("UPDATE sms_dispatches SET sent_at = ? WHERE id = ?",
                inSeconds(clock.instant()), dispatchId);
        if (recorded != 1) {
            throw new IllegalStateException("No dispatch to record");
        }
    }

    /** Forgets an SMS that certainly did not leave, and no other: a STOP then answers the one before it. */
    public void undoSmsDispatch(long dispatchId) {
        changeDispatches("DELETE FROM sms_dispatches WHERE id = ?", dispatchId);
    }

    /**
     * Forgets the other SMS sent to this entry, once one left or may have: a STOP can no longer answer them. To be called
     * in {@link #withoutConcurrentOptOut}, so that they are all earlier. Those not sent yet are kept.
     */
    public void forgetEarlierSmsDispatches(Long entryId, long dispatchId) {
        changeDispatches("DELETE FROM sms_dispatches WHERE waitlist_entry_id = ? AND id <> ? AND sent_at < ?",
                entryId, dispatchId, NOT_SENT);
    }

    private int changeDispatches(String sql, Object... values) {
        return retriedOnConflict(() -> dispatchConnections.update(sql, values));
    }

    private static LocalDateTime inSeconds(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.SECONDS), ZoneOffset.UTC);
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
        Instant now = clock.instant();
        AuditAction action = source == OptOutSource.TWILIO_21610
                ? AuditAction.WAITLIST_SMS_CARRIER_OPT_OUT_21610 : AuditAction.WAITLIST_SMS_OPTED_OUT;
        return changeEntries(ContactChannel.SMS, () -> idsOfPhone(phone), null, phone, locked -> {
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
                        ORDER BY d.sent_at DESC, d.id DESC
                        """, Map.of("ids", locked.stream().map(WaitlistEntry::getId).toList(), "now", inSeconds(now)));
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
        return changeEntries(ContactChannel.SMS, () -> idsOfPhone(phone), null, phone, locked -> {
            int changed = 0;
            for (WaitlistEntry entry : locked) {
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

    /**
     * Changes the entries of a contact, once the message being sent to it is over, in a transaction committed on return.
     * The entries are locked like the claims and the cancellations do, so that none of them is overwritten.
     *
     * <p>Tried again if the database gives up, or has no connection to give: Twilio does not repeat its requests, and the
     * opt-out would be lost.
     *
     * @param ids of the entries; read again under the lock, which may have been long to get
     * @param contact may be invalid: no message can then be sent to it, and there is nothing to wait for
     */
    private int changeEntries(ContactChannel channel, Supplier<Set<Long>> ids, Long clinicId, String contact,
            ToIntFunction<List<WaitlistEntry>> change) {
        String normalized = ContactNormalizer.normalize(channel, contact);
        String lock = normalized == null ? null : ContactSendLocks.hashOf(channel, clinicId, normalized);
        return retriedWithoutConnection(() -> retriedOnConflict(() -> {
            boolean known = newTransaction.execute(status -> {
                if (ids.get().isEmpty()) {
                    // Nothing is stored about a stranger, not even a hash.
                    return false;
                }
                if (lock != null) {
                    locks.createIfAbsent(lock);
                }
                return true;
            });
            if (!known) {
                return 0;
            }
            return newTransaction.execute(status -> {
                // Always before the entries: see ContactSendLocks.
                if (lock != null) {
                    locks.acquire(lock);
                }
                Set<Long> current = ids.get();
                return current.isEmpty() ? 0 : change.applyAsInt(entries.findAllByIdForUpdate(current));
            });
        }));
    }

    private static <T> T retriedOnConflict(Supplier<T> work) {
        for (int attempt = 1; ; attempt++) {
            try {
                return work.get();
            } catch (ConcurrencyFailureException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    /** All the opt-outs can be repeated without changing anything more: the connection may have been lost at the commit. */
    private static <T> T retriedWithoutConnection(Supplier<T> work) {
        long start = System.nanoTime();
        while (true) {
            try {
                return work.get();
            } catch (RuntimeException e) {
                WrappedErrors.throwIfError(e);
                long nextAttempt = System.nanoTime() - start + CONNECTION_RETRY_PAUSE.toNanos();
                if (!isConnectionFailure(e) || nextAttempt > CONNECTION_RETRY_WINDOW.toNanos()) {
                    throw e;
                }
                try {
                    Thread.sleep(CONNECTION_RETRY_PAUSE);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    /**
     * No connection was free in time, or it was lost. Spring has several exceptions for it, depending on who asked for the
     * connection; the one of the driver or of the pool is among their causes.
     */
    private static boolean isConnectionFailure(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof CannotCreateTransactionException || cause instanceof DataAccessResourceFailureException
                    || cause instanceof SQLTransientConnectionException
                    || cause instanceof SQLNonTransientConnectionException
                    || cause instanceof SQLRecoverableException) {
                return true;
            }
        }
        return false;
    }

    /** Unsubscribes the email of an entry from its clinic only; just this entry if it has no valid email. */
    public void unsubscribeEmailOf(Long entryId, Long clinicId, String email) {
        Instant now = clock.instant();
        Supplier<Set<Long>> ids = () -> {
            Set<Long> all = idsOfEmail(clinicId, email);
            all.add(entryId);
            return all;
        };
        changeEntries(ContactChannel.EMAIL, ids, clinicId, email, locked -> {
            List<WaitlistEntry> changed =
                    locked.stream().filter(entry -> entry.optOut(ContactChannel.EMAIL, now)).toList();
            changed.forEach(entry -> recordAudit(entry, AuditAction.WAITLIST_EMAIL_UNSUBSCRIBED, ContactChannel.EMAIL,
                    OptOutSource.PUBLIC_UNSUBSCRIBE));
            return changed.size();
        });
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

    private Set<Long> idsOfEmail(Long clinicId, String email) {
        Set<Long> ids = new TreeSet<>();
        String normalized = ContactNormalizer.email(email);
        if (normalized != null) {
            matching(ContactChannel.EMAIL, normalized, entries.findEmails(clinicId, normalized))
                    .forEach(found -> ids.add(found.id()));
        }
        return ids;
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
