package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.domain.UserRole;
import com.creneaulibre.backend.dto.AuthResponse;
import com.creneaulibre.backend.dto.LoginRequest;
import com.creneaulibre.backend.dto.RegisterRequest;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.UserRepository;
import com.creneaulibre.backend.security.TokenService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final String DEFAULT_SERVICE_NAME = "Consultation générale";
    private static final int DEFAULT_SERVICE_MINUTES = 30;

    private final ClinicRepository clinics;
    private final UserRepository users;
    private final ServiceRepository services;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final String unknownUserHash;

    public AuthService(ClinicRepository clinics, UserRepository users, ServiceRepository services,
            PasswordEncoder passwordEncoder, TokenService tokens) {
        this.clinics = clinics;
        this.users = users;
        this.services = services;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.unknownUserHash = passwordEncoder.encode("utilisateur-inconnu");
    }

    /** Crée la clinique, son OWNER et le service par défaut : tout ou rien. */
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (users.existsByEmail(request.email())) {
            throw emailAlreadyExists();
        }
        String slug = Slugs.from(request.clinicName());
        if (clinics.existsBySlug(slug)) {
            throw clinicSlugExists();
        }

        // Les contraintes UNIQUE tranchent entre deux inscriptions simultanées.
        Clinic clinic;
        try {
            clinic = clinics.saveAndFlush(new Clinic(request.clinicName(), slug, request.email()));
        } catch (DataIntegrityViolationException e) {
            throw clinicSlugExists();
        }
        User owner;
        try {
            owner = users.saveAndFlush(new User(
                    clinic, request.email(), passwordEncoder.encode(request.password()), UserRole.OWNER));
        } catch (DataIntegrityViolationException e) {
            throw emailAlreadyExists();
        }
        services.save(new com.creneaulibre.backend.domain.Service(
                clinic, DEFAULT_SERVICE_NAME, DEFAULT_SERVICE_MINUTES));

        return toResponse(owner);
    }

    public AuthResponse login(LoginRequest request) {
        User user = users.findByEmail(request.email()).orElse(null);
        // Un hachage est vérifié même sans utilisateur : le temps de réponse ne révèle pas les courriels inscrits.
        String hash = user == null ? unknownUserHash : user.getPasswordHash();
        if (!passwordEncoder.matches(request.password(), hash) || user == null) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Courriel ou mot de passe incorrect.");
        }
        return toResponse(user);
    }

    private AuthResponse toResponse(User user) {
        Clinic clinic = user.getClinic();
        return new AuthResponse(tokens.issue(user.getId(), clinic.getId()), clinic.getId(), clinic.getSlug(),
                clinic.getName(), user.getEmail());
    }

    private static ApiException emailAlreadyExists() {
        return new ApiException(HttpStatus.CONFLICT, "EMAIL_ALREADY_EXISTS", "Ce courriel est déjà utilisé.");
    }

    private static ApiException clinicSlugExists() {
        return new ApiException(
                HttpStatus.CONFLICT, "CLINIC_SLUG_EXISTS", "Une clinique porte déjà ce nom.");
    }
}
