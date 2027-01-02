package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.domain.UserRole;
import com.creneaulibre.backend.dto.AuthResponse;
import com.creneaulibre.backend.dto.LoginRequest;
import com.creneaulibre.backend.dto.MeResponse;
import com.creneaulibre.backend.dto.RegisterRequest;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.UserRepository;
import com.creneaulibre.backend.security.AdminAccounts;
import com.creneaulibre.backend.security.TokenService;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final String DEFAULT_SERVICE_NAME = "Consultation générale";
    private static final int DEFAULT_SERVICE_MINUTES = 30;
    static final Duration TRIAL_DURATION = Duration.ofDays(14);
    private static final int DEMO_ATTEMPTS = 3;
    private static final int DEMO_ID_LENGTH = 8;

    private final ClinicRepository clinics;
    private final UserRepository users;
    private final ServiceRepository services;
    private final DemoClinicSeeder demoClinics;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final Clock clock;
    private final AdminAccounts adminAccounts;
    private final String unknownUserHash;

    public AuthService(ClinicRepository clinics, UserRepository users, ServiceRepository services,
            DemoClinicSeeder demoClinics, PasswordEncoder passwordEncoder, TokenService tokens, Clock clock,
            AdminAccounts adminAccounts) {
        this.adminAccounts = adminAccounts;
        this.clinics = clinics;
        this.users = users;
        this.services = services;
        this.demoClinics = demoClinics;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.clock = clock;
        this.unknownUserHash = passwordEncoder.encode("utilisateur-inconnu");
    }

    /** Creates the clinic, with its trial, its OWNER and the default service: all or nothing. */
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (users.existsByEmail(request.email())) {
            throw ApiException.emailAlreadyExists();
        }
        String slug = Slugs.from(request.clinicName());
        if (clinics.existsBySlug(slug)) {
            throw clinicSlugExists();
        }

        // Les contraintes UNIQUE tranchent entre deux inscriptions simultanées.
        Clinic clinic = new Clinic(request.clinicName(), slug, request.email());
        clinic.setCalendarFeedToken(RandomTokens.next());
        clinic.startTrial(clock.instant().truncatedTo(ChronoUnit.SECONDS).plus(TRIAL_DURATION));
        try {
            clinic = clinics.saveAndFlush(clinic);
        } catch (DataIntegrityViolationException e) {
            throw clinicSlugExists();
        }
        User owner;
        try {
            owner = users.saveAndFlush(new User(
                    clinic, request.email(), passwordEncoder.encode(request.password()), UserRole.OWNER));
        } catch (DataIntegrityViolationException e) {
            throw ApiException.emailAlreadyExists();
        }
        services.save(new com.creneaulibre.backend.domain.Service(
                clinic, DEFAULT_SERVICE_NAME, DEFAULT_SERVICE_MINUTES));

        return openSession(owner);
    }

    /**
     * Creates a demo clinic of its own for the visitor. Not transactional: each attempt is a transaction, since one
     * that violated a UNIQUE constraint, because its random identifier is already taken, can only be rolled back.
     */
    public AuthResponse demo() {
        for (int attempt = 1; ; attempt++) {
            try {
                return openSession(demoClinics.create(RandomTokens.next().substring(0, DEMO_ID_LENGTH)));
            } catch (DataIntegrityViolationException e) {
                if (attempt == DEMO_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    public AuthResponse login(LoginRequest request) {
        User user = users.findByEmail(request.email()).orElse(null);
        // Un hachage est vérifié même sans utilisateur : le temps de réponse ne révèle pas les courriels inscrits.
        String hash = user == null ? unknownUserHash : user.getPasswordHash();
        if (!passwordEncoder.matches(request.password(), hash) || user == null) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Courriel ou mot de passe incorrect.");
        }
        return openSession(user);
    }

    /** @throws ApiException 401 if the account was deleted just after the token was checked */
    public MeResponse me(Long userId) {
        return users.findWithClinicById(userId).map(user -> MeResponse.from(user, adminAccounts.isAdminAccount(user.getClinic()))).orElseThrow(() -> new ApiException(
                HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Ce compte n'existe plus."));
    }

    /** Issues the JWT of the user, whose clinic must be loaded or loadable. */
    public AuthResponse openSession(User user) {
        Clinic clinic = user.getClinic();
        return new AuthResponse(tokens.issue(user.getId(), clinic.getId(), user.getRole()), clinic.getId(),
                clinic.getSlug(), clinic.getName(), user.getEmail(), user.getRole());
    }

    private static ApiException clinicSlugExists() {
        return new ApiException(
                HttpStatus.CONFLICT, "CLINIC_SLUG_EXISTS", "Une clinique porte déjà ce nom.");
    }
}
