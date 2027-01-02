package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.UserRole;
import com.creneaulibre.backend.dto.AdminStatsResponse;
import com.creneaulibre.backend.dto.AdminStatsResponse.ClinicStats;
import com.creneaulibre.backend.dto.AdminStatsResponse.DailySessions;
import com.creneaulibre.backend.dto.AdminStatsResponse.DemoSessions;
import com.creneaulibre.backend.dto.AdminStatsResponse.SmsLatency;
import com.creneaulibre.backend.dto.AdminStatsResponse.Totals;
import com.creneaulibre.backend.repository.AdminStatsRepository;
import com.creneaulibre.backend.repository.FillByCancellationRepository;
import com.creneaulibre.backend.repository.SmsLatencyRepository;
import com.creneaulibre.backend.repository.AdminStatsRepository.AuditLogs;
import com.creneaulibre.backend.repository.AdminStatsRepository.ClinicEmail;
import com.creneaulibre.backend.repository.AdminStatsRepository.Count;
import com.creneaulibre.backend.repository.AdminStatsRepository.Entries;
import com.creneaulibre.backend.repository.AdminStatsRepository.Offers;
import com.creneaulibre.backend.repository.AdminStatsRepository.Slots;
import com.creneaulibre.backend.security.AdminProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Usage of the application by the clinics and by the visitors of the demo, in a fixed number of queries. */
@Service
public class AdminStatsService {

    private static final int DAYS = 30;
    private static final int RECENT_DAYS = 7;

    private static final Comparator<ClinicStats> MOST_RECENTLY_ACTIVE_FIRST =
            Comparator.comparing(ClinicStats::lastActivityAt).thenComparing(ClinicStats::id).reversed();

    private final AdminStatsRepository repository;
    private final SmsLatencyRepository smsLatency;
    private final FillByCancellationRepository fillByCancellation;
    private final DemoSessionCounter demoSessions;
    private final AdminProperties admin;
    private final Clock clock;

    public AdminStatsService(AdminStatsRepository repository, SmsLatencyRepository smsLatency,
            FillByCancellationRepository fillByCancellation, DemoSessionCounter demoSessions, AdminProperties admin,
            Clock clock) {
        this.repository = repository;
        this.smsLatency = smsLatency;
        this.fillByCancellation = fillByCancellation;
        this.demoSessions = demoSessions;
        this.admin = admin;
        this.clock = clock;
    }

    /** The caller must have been recognized as an administrator. */
    @Transactional(readOnly = true)
    public AdminStatsResponse stats() {
        return stats("7d");
    }

    /** The caller must have been recognized as an administrator. */
    @Transactional(readOnly = true)
    public AdminStatsResponse stats(String window) {
        int latencyDays = switch (window) {
            case "7d" -> RECENT_DAYS;
            case "30d" -> DAYS;
            default -> throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "INVALID_PARAMETER", "Valeur invalide pour le paramètre « window » (attendu : 7d ou 30d).");
        };
        Instant now = clock.instant();
        Set<Long> internalIds = internalClinicIds();
        Map<Boolean, List<ClinicStats>> clinics = clinicStats().stream()
                .sorted(MOST_RECENTLY_ACTIVE_FIRST)
                .collect(Collectors.partitioningBy(clinic -> internalIds.contains(clinic.id())));
        List<ClinicStats> real = clinics.get(false);
        List<ClinicStats> internal = clinics.get(true);
        SmsLatency computed = SmsLatencyCalculator.compute(
                window, smsLatency.findFinalSmsSince(now.minus(Duration.ofDays(latencyDays))));
        SmsLatency latency = new SmsLatency(
                computed.window(), computed.count(), computed.p50Ms(), computed.p95Ms(), computed.under30sPct(),
                computed.queueP50Ms(), computed.queueP95Ms(), computed.carrierP50Ms(), computed.carrierP95Ms(),
                computed.failedPct(), smsLatency.countUnresolvedDeliveries());
        return new AdminStatsResponse(
                now.truncatedTo(ChronoUnit.SECONDS),
                new Totals(real.size(), internal.size(), repository.countDemoClinics()),
                demoSessions(LocalDate.ofInstant(now, DemoSessionCounter.ZONE)),
                real,
                internal,
                latency,
                FillByCancellationCalculator.compute(
                        window, fillByCancellation.findCancellationsSince(now.minus(Duration.ofDays(latencyDays)), now)));
    }

    /** Clinics owned by an administrator; a listed STAFF member does not make a clinic internal. */
    private Set<Long> internalClinicIds() {
        Set<String> emails = admin.normalizedEmails();
        if (emails.isEmpty()) {
            return Set.of();
        }
        return repository.findOwnersByEmails(emails).stream()
                .filter(user -> admin.isAdminAccount(UserRole.OWNER, false, user.email()))
                .map(ClinicEmail::clinicId)
                .collect(Collectors.toSet());
    }

    private List<ClinicStats> clinicStats() {
        List<Clinic> clinics = repository.findClinics();
        Map<Long, Count> users = byClinic(repository.countUsers(), Count::clinicId);
        Map<Long, Count> services = byClinic(repository.countServices(), Count::clinicId);
        Map<Long, Slots> slots = byClinic(repository.summarizeSlots(), Slots::clinicId);
        Map<Long, Entries> waitlist = byClinic(repository.summarizeWaitlist(), Entries::clinicId);
        Map<Long, Offers> offers = byClinic(repository.summarizeOffers(), Offers::clinicId);
        Map<Long, AuditLogs> auditLogs = byClinic(repository.summarizeAuditLogs(), AuditLogs::clinicId);

        return clinics.stream().map(clinic -> {
            Long id = clinic.getId();
            Slots slot = slots.getOrDefault(id, new Slots(id, 0, null, null));
            Entries entry = waitlist.getOrDefault(id, new Entries(id, 0, null));
            Offers offer = offers.getOrDefault(id, new Offers(id, 0, 0, null, null));
            AuditLogs auditLog = auditLogs.getOrDefault(id, new AuditLogs(id, null));
            return ClinicStats.of(clinic,
                    users.getOrDefault(id, new Count(id, 0)).total(),
                    services.getOrDefault(id, new Count(id, 0)).total(),
                    slot.total(), entry.total(), offer.sent(), offer.claimed(),
                    latest(clinic.getCreatedAt(), slot.lastCreatedAt(), slot.lastUpdatedAt(), entry.lastCreatedAt(),
                            offer.lastSentAt(), offer.lastClaimedAt(), auditLog.lastCreatedAt()));
        }).toList();
    }

    private DemoSessions demoSessions(LocalDate today) {
        LocalDate first = today.minusDays(DAYS - 1);
        Map<LocalDate, Integer> counts = demoSessions.countsBetween(first, today);
        List<DailySessions> daily = first.datesUntil(today.plusDays(1))
                .map(day -> new DailySessions(day, counts.getOrDefault(day, 0)))
                .toList();
        return new DemoSessions(sum(daily.subList(DAYS - RECENT_DAYS, DAYS)), sum(daily), daily);
    }

    private static long sum(List<DailySessions> days) {
        return days.stream().mapToLong(DailySessions::sessions).sum();
    }

    /** The creation date of a clinic is never null, hence neither is the result. */
    private static Instant latest(Instant... dates) {
        return Stream.of(dates).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElseThrow();
    }

    private static <T> Map<Long, T> byClinic(List<T> rows, Function<T, Long> clinicId) {
        return rows.stream().collect(Collectors.toMap(clinicId, Function.identity()));
    }
}
