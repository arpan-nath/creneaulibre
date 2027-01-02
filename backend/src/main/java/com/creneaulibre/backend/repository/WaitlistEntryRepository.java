package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.WaitlistEntry;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface WaitlistEntryRepository extends JpaRepository<WaitlistEntry, Long> {

    List<WaitlistEntry> findByClinicIdOrderByCreatedAtAscIdAsc(Long clinicId);

    boolean existsByIdAndClinicId(Long id, Long clinicId);

    @Query("select e.clinic.id from WaitlistEntry e where e.id = :id")
    Optional<Long> findClinicId(Long id);

    record Contact(String email, String phone) {
    }

    /** Coordonnées, telles que stockées, des inscriptions WAITING ou NOTIFIED. */
    @Query("""
            select new com.creneaulibre.backend.repository.WaitlistEntryRepository$Contact(
                e.patientEmail, e.patientPhone)
            from WaitlistEntry e
            where e.clinic.id = :clinicId and e.service.id = :serviceId
                and e.status in (WaitlistStatus.WAITING, WaitlistStatus.NOTIFIED)
            """)
    List<Contact> findActiveContacts(Long clinicId, Long serviceId);

    @Query("""
            select count(e) from WaitlistEntry e
            where e.clinic.id = :clinicId and e.status in (WaitlistStatus.WAITING, WaitlistStatus.NOTIFIED)
            """)
    long countActive(Long clinicId);

    /** With its clinic, for the public page. */
    @Query("select e from WaitlistEntry e join fetch e.clinic where e.unsubscribeToken = :token")
    Optional<WaitlistEntry> findByUnsubscribeToken(String token);

    /** Email or phone number, as stored. */
    record IdentifiedContact(Long id, Long clinicId, String contact) {
    }

    /**
     * Candidates only, in all the clinics, to be compared by ContactNormalizer.
     *
     * @param digits possible digits of the number, whatever its separators
     */
    @Query("""
            select new com.creneaulibre.backend.repository.WaitlistEntryRepository$IdentifiedContact(
                e.id, e.clinic.id, e.patientPhone)
            from WaitlistEntry e
            where cast(function('regexp_replace', e.patientPhone, '[^0-9]', '') as string) in :digits
            """)
    List<IdentifiedContact> findPhones(Collection<String> digits);

    /** Same as {@link #findPhones}, among the opted-out entries, which an index gives. */
    @Query("""
            select new com.creneaulibre.backend.repository.WaitlistEntryRepository$IdentifiedContact(
                e.id, e.clinic.id, e.patientPhone)
            from WaitlistEntry e
            where e.smsOptedOutAt is not null
                and cast(function('regexp_replace', e.patientPhone, '[^0-9]', '') as string) in :digits
            """)
    List<IdentifiedContact> findOptedOutPhones(Collection<String> digits);

    /** An entry that blocks an SMS, whether its clinic may know why, and since when (see WaitlistEntry). */
    record SmsOptOut(Long clinicId, String phone, boolean hidden, Instant optedOutAt, Instant lastAt, Long lastId) {
    }

    @Query("""
            select new com.creneaulibre.backend.repository.WaitlistEntryRepository$SmsOptOut(
                e.clinic.id, e.patientPhone, e.smsOptOutHidden, e.smsOptedOutAt, e.smsLastOptOutAt,
                e.smsLastOptOutId)
            from WaitlistEntry e
            where e.smsOptedOutAt is not null
                and cast(function('regexp_replace', e.patientPhone, '[^0-9]', '') as string) in :digits
            """)
    List<SmsOptOut> findSmsOptOuts(Collection<String> digits);

    /**
     * Candidates only, in one clinic, to be compared by ContactNormalizer: the collation of MySQL ignores accents.
     *
     * @param email in lower case
     */
    @Query("""
            select new com.creneaulibre.backend.repository.WaitlistEntryRepository$IdentifiedContact(
                e.id, e.clinic.id, e.patientEmail)
            from WaitlistEntry e
            where e.clinic.id = :clinicId and lower(trim(e.patientEmail)) = :email
            """)
    List<IdentifiedContact> findEmails(Long clinicId, String email);

    /** Same as {@link #findEmails}, among the unsubscribed entries, which an index gives. */
    @Query("""
            select new com.creneaulibre.backend.repository.WaitlistEntryRepository$IdentifiedContact(
                e.id, e.clinic.id, e.patientEmail)
            from WaitlistEntry e
            where e.clinic.id = :clinicId and e.emailUnsubscribedAt is not null
                and lower(trim(e.patientEmail)) = :email
            """)
    List<IdentifiedContact> findUnsubscribedEmails(Long clinicId, String email);

    /** Sans verrou ni chargement : l'état des entrées ne doit être lu qu'une fois celles-ci verrouillées. */
    @Query("""
            select e.id from WaitlistEntry e
            where e.clinic.id = :clinicId and e.service.id = :serviceId and e.status = WaitlistStatus.WAITING
            """)
    List<Long> findWaitingIds(Long clinicId, Long serviceId);

    @Query("""
            select e.id from WaitlistEntry e
            where e.status = WaitlistStatus.NOTIFIED and not exists (
                select 1 from SlotOffer o where o.waitlistEntry = e and o.status = OfferStatus.PENDING)
            """)
    List<Long> findNotifiedIdsWithoutPendingOffer();

    /**
     * SELECT ... FOR UPDATE, par id croissant : l'ordre commun à toutes les transactions, contre les interblocages.
     * Le seul critère est la clé primaire, car MySQL verrouille dans l'ordre de l'index parcouru, pas de ORDER BY.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from WaitlistEntry e where e.id in :ids order by e.id")
    List<WaitlistEntry> findAllByIdForUpdate(Collection<Long> ids);

    /** Replaces the unsubscribe token of a removed entry, so that its old unsubscribe link finds nothing. */
    @Modifying
    @Query(value = "UPDATE waitlist_entries SET unsubscribe_token = :token WHERE id = :id", nativeQuery = true)
    void replaceUnsubscribeToken(Long id, String token);
}
