package com.creneaulibre.backend.consent;

import com.creneaulibre.backend.config.WrappedErrors;
import com.creneaulibre.backend.consent.InboundOptOut.Type;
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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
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
 * <p>A request is first recorded by {@link InboundOptOuts}, then applied here to the entries by a scheduled task. Meanwhile,
 * {@link #pendingStatus} already blocks the messages.
 *
 * <p>The database only narrows down the candidates: contacts are compared in their canonical form, in Java, since those
 * stored before v1.4 or typed by a clinic are not in that form.
 */
@Component
public class ContactOptOuts {

    private static final Logger log = LoggerFactory.getLogger(ContactOptOuts.class);

    private static final int MAX_ATTEMPTS = 5;

    /**
     * The transaction that applies a request, and what it waits for an entry within it. Short, since the other requests
     * wait, and the lock of the contact is held: it is tried again at the next run.
     */
    private static final int APPLY_TIMEOUT_SECONDS = 3;
    private static final Duration ENTRY_WAIT = Duration.ofSeconds(1);

    /** Between two looks at an entry. */
    private static final Duration ENTRY_LOCK_PAUSE = Duration.ofMillis(25);

    /** sent_at of an SMS that was not handed to the provider yet: after any STOP, which therefore cannot answer it. */
    private static final LocalDateTime NOT_SENT = LocalDateTime.of(9999, 1, 1, 0, 0);

    private final WaitlistEntryRepository entries;
    private final AuditService audit;
    private final Clock clock;
    private final TransactionTemplate newTransaction;
    private final TransactionTemplate applying;
    private final PlatformTransactionManager transactionManager;
    private final DispatchConnections dispatchConnections;
    private final ContactSendLocks locks;
    private final InboundOptOuts inbox;
    private final ContactSuppressions suppressions;
    private final ContactHasher hasher;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;

    public ContactOptOuts(WaitlistEntryRepository entries, AuditService audit, Clock clock,
            PlatformTransactionManager transactionManager, JdbcTemplate jdbc,
            DispatchConnections dispatchConnections, ContactSendLocks locks, InboundOptOuts inbox,
            ContactSuppressions suppressions, ContactHasher hasher) {
        this.jdbc = jdbc;
        this.namedJdbc = new NamedParameterJdbcTemplate(jdbc);
        this.entries = entries;
        this.audit = audit;
        this.clock = clock;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.newTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.applying = new TransactionTemplate(transactionManager, newTransaction);
        this.applying.setTimeout(APPLY_TIMEOUT_SECONDS);
        this.transactionManager = transactionManager;
        this.dispatchConnections = dispatchConnections;
        this.locks = locks;
        this.inbox = inbox;
        this.suppressions = suppressions;
        this.hasher = hasher;
    }

    /**
     * Runs a sending, from the check of the consent to the answer of the provider, while no opt-out of this contact can
     * be applied. Either the opt-out is applied before, and the check sees it in the entries, or it waits for the end of
     * the work, and the check sees it in the inbox.
     *
     * <p>Only the lock of the contact is held (see {@link ContactSendLocks}), no slot, offer nor entry: a claim never waits
     * for a provider. The work must not lock any of them either.
     *
     * <p>The lock belongs to a transaction that only reads, and is always rolled back. The work reads in it, and so needs
     * no other connection of the pool: a peak of requests could hold them all. For the same reason, what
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
        TransactionStatus held = transactionManager.getTransaction(newTransaction);
        try {
            // Without the entry, the check of the consent refuses the message.
            Long clinicId = channel == ContactChannel.EMAIL ? entries.findClinicId(entryId).orElse(null) : null;
            locks.acquire(List.of(ContactSendLocks.stripeOf(channel, clinicId, normalized)));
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
        String normalized = ContactNormalizer.normalize(channel, contact);
        if (normalized == null) {
            return false;
        }
        return optedOutEntries(channel, clinicId, normalized).findAny().isPresent()
                || suppressions.isSuppressed(channel, clinicId, normalized);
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
        return optedOutEntries(channel, clinicId, normalized).anyMatch(found -> found.clinicId().equals(clinicId))
                || suppressions.isSuppressed(channel, clinicId, normalized);
    }

    /**
     * Same question as {@link #isOptedOut}, about the opt-outs received and not applied to the entries yet.
     *
     * @return OK if there is none; OPTED_OUT if this clinic will see it once it is applied; otherwise UNAVAILABLE
     */
    public ChannelConsentStatus pendingStatus(ContactChannel channel, Long clinicId, String contact) {
        String normalized = ContactNormalizer.normalize(channel, contact);
        Optional<InboundOptOut> pending =
                normalized == null ? Optional.empty() : inbox.pendingOptOut(channel, clinicId, normalized);
        if (pending.isEmpty()) {
            return ChannelConsentStatus.OK;
        }
        if (pending.get().type() == InboundOptOut.Type.UNKNOWN) {
            return ChannelConsentStatus.UNAVAILABLE;
        }
        boolean known = channel == ContactChannel.EMAIL
                || clinicOfSmsOptOut(pending.get(), idsOfPhone(normalized)).filter(clinicId::equals).isPresent();
        return known ? ChannelConsentStatus.OPTED_OUT : ChannelConsentStatus.UNAVAILABLE;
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
        return combine(entry, own, entries.findSmsOptOuts(digitsOf(normalized)),
                suppressions.isSuppressed(ContactChannel.SMS, null, normalized));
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
        Map<String, String> hashesByPhone = new HashMap<>();
        for (WaitlistEntry entry : list) {
            String normalized = ContactNormalizer.phone(entry.getPatientPhone());
            if (normalized != null) {
                digits.addAll(digitsOf(normalized));
                hashesByPhone.computeIfAbsent(normalized, hasher::hashNormalized);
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
        Set<String> suppressedHashes = suppressions.findSuppressedSmsHashes(hashesByPhone.values());
        Map<Long, ChannelConsentStatus> statuses = new HashMap<>();
        for (WaitlistEntry entry : list) {
            ChannelConsentStatus own = entry.consentStatus(ContactChannel.SMS);
            String normalized = ContactNormalizer.phone(entry.getPatientPhone());
            statuses.put(entry.getId(), own == ChannelConsentStatus.NOT_PROVIDED || normalized == null
                    ? own : combine(entry, own, byPhone.getOrDefault(normalized, List.of()),
                            suppressedHashes.contains(hashesByPhone.get(normalized))));
        }
        return statuses;
    }

    private static ChannelConsentStatus combine(WaitlistEntry entry, ChannelConsentStatus own, List<SmsOptOut> found,
            boolean suppressed) {
        if (own == ChannelConsentStatus.OPTED_OUT) {
            return own;
        }
        String normalized = ContactNormalizer.phone(entry.getPatientPhone());
        List<SmsOptOut> same = found.stream()
                .filter(f -> normalized != null && normalized.equals(ContactNormalizer.phone(f.phone()))).toList();
        if (same.stream().anyMatch(f -> !f.hidden() && f.clinicId().equals(entry.getClinic().getId()))) {
            return ChannelConsentStatus.OPTED_OUT;
        }
        return same.isEmpty() && !suppressed ? own : ChannelConsentStatus.UNAVAILABLE;
    }

    /** Copies the earlier opt-outs of its contacts to a new entry, hidden where the clinic does not know them. */
    public void applyTo(WaitlistEntry entry, Instant now) {
        Long clinicId = entry.getClinic().getId();
        if (isOptedOutInClinic(ContactChannel.EMAIL, clinicId, entry.getPatientEmail())) {
            entry.optOut(ContactChannel.EMAIL, now);
        }
        String phone = ContactNormalizer.phone(entry.getPatientPhone());
        if (phone == null) {
            return;
        }
        List<SmsOptOut> same = entries.findSmsOptOuts(digitsOf(phone)).stream()
                .filter(found -> phone.equals(ContactNormalizer.phone(found.phone()))).toList();
        Optional<Instant> suppressedAt = suppressions.findSmsCreatedAt(phone);
        boolean known = same.stream().anyMatch(found -> !found.hidden() && found.clinicId().equals(clinicId));
        // With the dates of the opt-out, not of the entry: a START received in between is later than the STOP.
        Optional<SmsOptOut> latest = same.stream()
                .max(Comparator.comparing(found -> found.lastAt() == null ? found.optedOutAt() : found.lastAt()));
        if (latest.isPresent()) {
            SmsOptOut last = latest.get();
            Instant lastAt = last.lastAt() == null ? last.optedOutAt() : last.lastAt();
            Instant effectiveLastAt = suppressedAt.filter(at -> at.isAfter(lastAt)).orElse(last.lastAt());
            entry.inheritSmsOptOut(last.optedOutAt(), effectiveLastAt, last.lastId(), !known);
        } else if (suppressedAt.isPresent()) {
            Instant at = suppressedAt.get();
            entry.inheritSmsOptOut(at, at, null, true);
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
     * Applies a request of the inbox to the entries of its contact, and marks it as processed, in a transaction of its own.
     * Never waits for a message: while one is being sent to the contact, the caller has to try again later, and no
     * connection is kept meanwhile.
     *
     * <p>The entries are locked like the claims and the cancellations do, so that none of them is overwritten. Applying a
     * request twice changes nothing more.
     *
     * @param request claimed by the caller
     * @return the number of entries that changed; empty if a message is being sent to the contact, or if an earlier request
     *     of the same contact is not applied yet
     * @throws OptOutTimeoutException if something else held the entries for too long; to be tried again later as well
     */
    public OptionalInt tryApply(InboundOptOut request) {
        if (request.type() == Type.UNKNOWN) {
            throw new IllegalStateException("Unknown type");
        }
        try {
            return applying.execute(status -> {
                // Always before the entries: see ContactSendLocks.
                if (!locks.tryAcquire(stripesOf(request)) || !inbox.isNext(request)) {
                    return OptionalInt.empty();
                }
                Set<Long> ids = idsOf(request);
                lockEntries(ids);
                List<WaitlistEntry> locked = ids.isEmpty() ? List.of() : entries.findAllByIdForUpdate(ids);
                int changed = switch (request.type()) {
                    case STOP, CARRIER_21610 -> optOutSms(request, locked);
                    case START -> optInSms(request, locked);
                    case UNSUBSCRIBE -> unsubscribe(request, locked);
                    case UNKNOWN -> throw new IllegalStateException("Unknown type");
                };
                inbox.markProcessed(request);
                return OptionalInt.of(changed);
            });
        } catch (RuntimeException e) {
            WrappedErrors.throwIfError(e);
            if (e instanceof ConcurrencyFailureException || OptOutRetries.isTimeout(e)) {
                throw new OptOutTimeoutException(e);
            }
            throw e;
        }
    }

    /** None without a valid contact: no message can be sent to it. */
    private static List<Integer> stripesOf(InboundOptOut request) {
        return request.contactKey() == null ? List.of() : List.of(ContactSendLocks.stripeOf(
                request.type().channel(), request.clinicId(), request.contactKey()));
    }

    private Set<Long> idsOf(InboundOptOut request) {
        if (request.type().channel() == ContactChannel.SMS) {
            return idsOfPhone(request.contactKey());
        }
        // The entry of the link as well, even if its email is not valid.
        Set<Long> ids = idsOfEmail(request.clinicId(), request.contactKey());
        // None if an administrator corrected a row of an unknown type: see docs/DEPLOYMENT.md.
        if (request.entryId() != null) {
            ids.add(request.entryId());
        }
        return ids;
    }

    /** All the entries of the phone number, in all the clinics, plus a persistent suppression even if none exist. */
    private int optOutSms(InboundOptOut request, List<WaitlistEntry> locked) {
        if (request.contactKey() != null) {
            suppressions.record(ContactChannel.SMS, null, request.contactKey(),
                    request.type().source().name(), request.receivedAt());
        }
        AuditAction action = request.type() == Type.CARRIER_21610
                ? AuditAction.WAITLIST_SMS_CARRIER_OPT_OUT_21610 : AuditAction.WAITLIST_SMS_OPTED_OUT;
        List<WaitlistEntry> known = locked.stream().filter(e -> e.getSmsOptedOutAt() != null).toList();
        Set<Long> attributed = new HashSet<>();
        if (known.isEmpty()) {
            clinicOfSmsOptOut(request, locked.stream().map(WaitlistEntry::getId).toList()).ifPresent(attributed::add);
        } else {
            // A repeated opt-out keeps the clinic of the first one.
            known.stream().filter(e -> !e.isSmsOptOutHidden()).forEach(e -> attributed.add(e.getClinic().getId()));
        }
        int changed = 0;
        for (WaitlistEntry entry : locked) {
            boolean optedOut = entry.getSmsOptedOutAt() != null;
            boolean hidden = !attributed.contains(entry.getClinic().getId());
            // Even if it is already opted out: this request may be the last one.
            entry.optOutSms(request.receivedAt(), request.id(), hidden);
            if (optedOut) {
                continue;
            }
            changed++;
            if (!hidden) {
                recordAudit(entry, action, request.type());
            }
        }
        return changed;
    }

    /**
     * The only clinic that may know of an SMS opt-out: the one whose SMS got the error 21610, or the one of the last SMS
     * sent to the number before the STOP. Empty if nobody knows.
     *
     * @param ids of the entries of the number
     */
    private Optional<Long> clinicOfSmsOptOut(InboundOptOut request, Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Optional.empty();
        }
        if (request.type() == Type.CARRIER_21610) {
            // Not contains(): a sorted set does not accept a null.
            return ids.stream().anyMatch(id -> id.equals(request.entryId())) ? entries.findClinicId(request.entryId()) : Optional.empty();
        }
        return namedJdbc.queryForList("""
                SELECT e.clinic_id
                FROM sms_dispatches d
                JOIN waitlist_entries e ON e.id = d.waitlist_entry_id
                JOIN clinics c ON c.id = e.clinic_id
                WHERE e.id IN (:ids) AND c.is_demo = FALSE AND d.sent_at <= :at
                ORDER BY d.sent_at DESC, d.id DESC LIMIT 1
                """, Map.of("ids", ids, "at", inSeconds(request.receivedAt())), Long.class).stream().findFirst();
    }

    /**
     * Cancels the SMS opt-out of all the entries of a phone number, at the request of its owner only, and if it came after
     * their last opt-out. The inbox gives the order of what it holds, but a START can be recorded late, once a later STOP was
     * applied and deleted. All the entries or none: a single one that is opted out blocks the number.
     */
    private int optInSms(InboundOptOut request, List<WaitlistEntry> locked) {
        boolean afterEntries = locked.stream()
                .allMatch(entry -> entry.isSmsOptOutBefore(request.receivedAt(), request.id()));
        boolean afterSuppression = request.contactKey() == null
                || suppressions.findSmsCreatedAt(request.contactKey())
                        .map(at -> request.receivedAt().isAfter(at))
                        .orElse(true);
        if (!afterEntries || !afterSuppression) {
            // No audit event: nothing changes for the clinics.
            log.warn("OPT_IN_IGNORED id={}: received before the last SMS opt-out of its number, or in the same second",
                    request.id());
            return 0;
        }
        if (request.contactKey() != null) {
            suppressions.deleteSms(request.contactKey());
        }
        int changed = 0;
        for (WaitlistEntry entry : locked) {
            boolean hidden = entry.isSmsOptOutHidden();
            if (entry.clearSmsOptOut()) {
                changed++;
                // The other clinics never learned of the opt-out: they get no audit event about its end either.
                if (!hidden) {
                    recordAudit(entry, AuditAction.WAITLIST_SMS_OPTED_IN, request.type());
                }
            }
        }
        return changed;
    }

    /** The email in its clinic only, plus a persistent suppression even if no entry matches. */
    private int unsubscribe(InboundOptOut request, List<WaitlistEntry> locked) {
        if (request.contactKey() != null && request.clinicId() != null) {
            suppressions.record(ContactChannel.EMAIL, request.clinicId(), request.contactKey(),
                    request.type().source().name(), request.receivedAt());
        }
        int changed = 0;
        for (WaitlistEntry entry : locked) {
            if (entry.optOut(ContactChannel.EMAIL, request.receivedAt())) {
                changed++;
                recordAudit(entry, AuditAction.WAITLIST_EMAIL_UNSUBSCRIBED, request.type());
            }
        }
        return changed;
    }

    private void recordAudit(WaitlistEntry entry, AuditAction action, Type type) {
        // No actor, even if somebody is signed in: the author is the patient.
        audit.recordAs(null, entry.getClinic().getId(), action, AuditEntityType.WAITLIST_ENTRY, entry.getId(),
                Map.of("source", type.source(), "channel", type.channel()));
    }

    /**
     * By increasing id, like everybody, and until the end of the transaction. Each one is asked for again rather than waited
     * for: a session would wait as long as innodb_lock_wait_timeout allows. The claims only hold them for a moment.
     */
    private void lockEntries(Set<Long> ids) {
        long start = System.nanoTime();
        for (Long id : new TreeSet<>(ids)) {
            while (jdbc.queryForList("SELECT id FROM waitlist_entries WHERE id = ? FOR UPDATE SKIP LOCKED", Long.class, id)
                    .isEmpty()) {
                if (jdbc.queryForList("SELECT id FROM waitlist_entries WHERE id = ?", Long.class, id).isEmpty()) {
                    // Deleted meanwhile.
                    break;
                }
                if (System.nanoTime() - start > ENTRY_WAIT.toNanos() || !OptOutRetries.paused(ENTRY_LOCK_PAUSE)) {
                    throw new OptOutTimeoutException();
                }
            }
        }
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
