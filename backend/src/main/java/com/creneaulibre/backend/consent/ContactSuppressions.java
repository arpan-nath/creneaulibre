package com.creneaulibre.backend.consent;

import com.creneaulibre.backend.domain.ContactChannel;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Persistent keyed-hash suppression list ({@code contact_suppressions}, V11). Survives waitlist entry erasure and
 * opt-outs received when no entry exists. SMS suppressions are global ({@code clinic_id IS NULL}, scope 0); email
 * suppressions are per clinic. Never logs contacts or hashes.
 */
@Component
public class ContactSuppressions {

    private static final long GLOBAL_SCOPE = 0L;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final ContactHasher hasher;

    public ContactSuppressions(JdbcTemplate jdbc, ContactHasher hasher) {
        this.jdbc = jdbc;
        this.namedJdbc = new NamedParameterJdbcTemplate(jdbc);
        this.hasher = hasher;
    }

    /**
     * Records or refreshes a suppression idempotently. Keeps the latest {@code created_at} so an out-of-order older
     * opt-out never moves the timestamp backwards.
     */
    public void record(ContactChannel channel, Long clinicId, String normalizedContact, String source,
            Instant createdAt) {
        Long storedClinicId = channel == ContactChannel.SMS ? null : clinicId;
        if (channel == ContactChannel.EMAIL && storedClinicId == null) {
            throw new IllegalArgumentException("Email suppression requires a clinic id");
        }
        long scope = storedClinicId == null ? GLOBAL_SCOPE : storedClinicId;
        String hash = hasher.hashNormalized(normalizedContact);
        LocalDateTime at = toColumn(createdAt);

        Optional<Instant> existing = findCreatedAt(channel, scope, hash);
        if (existing.isPresent()) {
            if (createdAt.truncatedTo(ChronoUnit.MICROS).isAfter(existing.get())) {
                jdbc.update("""
                        UPDATE contact_suppressions SET created_at = ?, source = ?
                        WHERE channel = ? AND scope_clinic_id = ? AND contact_hash = ?""",
                        at, source, channel.name(), scope, hash);
            }
            return;
        }
        try {
            jdbc.update("""
                    INSERT INTO contact_suppressions (clinic_id, channel, contact_hash, source, created_at)
                    VALUES (?, ?, ?, ?, ?)""",
                    storedClinicId, channel.name(), hash, source, at);
        } catch (DuplicateKeyException concurrent) {
            // Concurrent insert of the same suppression: update if this timestamp is later.
            jdbc.update("""
                    UPDATE contact_suppressions SET created_at = ?, source = ?
                    WHERE channel = ? AND scope_clinic_id = ? AND contact_hash = ? AND created_at < ?""",
                    at, source, channel.name(), scope, hash, at);
        }
    }

    /** Deletes the global SMS suppression for a normalized phone number (on START). */
    public void deleteSms(String normalizedPhone) {
        String hash = hasher.hashNormalized(normalizedPhone);
        jdbc.update("DELETE FROM contact_suppressions WHERE channel = 'SMS' AND scope_clinic_id = ? AND contact_hash = ?",
                GLOBAL_SCOPE, hash);
    }

    /** Returns the timestamp of the global SMS suppression for a normalized phone number, if present. */
    public Optional<Instant> findSmsCreatedAt(String normalizedPhone) {
        String hash = hasher.hashNormalized(normalizedPhone);
        return findCreatedAt(ContactChannel.SMS, GLOBAL_SCOPE, hash);
    }

    /** Whether this normalized contact is suppressed on this channel (global for SMS, per clinic for EMAIL). */
    public boolean isSuppressed(ContactChannel channel, Long clinicId, String normalizedContact) {
        if (channel == ContactChannel.EMAIL && clinicId == null) {
            return false;
        }
        long scope = channel == ContactChannel.SMS ? GLOBAL_SCOPE : clinicId;
        String hash = hasher.hashNormalized(normalizedContact);
        return !jdbc.queryForList("""
                SELECT 1 FROM contact_suppressions
                WHERE channel = ? AND scope_clinic_id = ? AND contact_hash = ? LIMIT 1""",
                Integer.class, channel.name(), scope, hash).isEmpty();
    }

    /** Batch lookup of global SMS suppressions by contact hash, for {@link ContactOptOuts#smsStatuses}. */
    public Set<String> findSuppressedSmsHashes(Collection<String> hashes) {
        if (hashes.isEmpty()) {
            return Set.of();
        }
        List<String> found = namedJdbc.queryForList("""
                SELECT contact_hash FROM contact_suppressions
                WHERE channel = 'SMS' AND scope_clinic_id = :scope AND contact_hash IN (:hashes)""",
                Map.of("scope", GLOBAL_SCOPE, "hashes", hashes), String.class);
        return new HashSet<>(found);
    }

    private Optional<Instant> findCreatedAt(ContactChannel channel, long scope, String hash) {
        List<LocalDateTime> rows = jdbc.queryForList("""
                SELECT created_at FROM contact_suppressions
                WHERE channel = ? AND scope_clinic_id = ? AND contact_hash = ? LIMIT 1""",
                LocalDateTime.class, channel.name(), scope, hash);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst().toInstant(ZoneOffset.UTC));
    }

    private static LocalDateTime toColumn(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
    }
}
