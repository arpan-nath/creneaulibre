package com.creneaulibre.backend.security;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.repository.UserRepository;
import org.springframework.stereotype.Component;

/** Whether a clinic is an admin account: a non-demo clinic whose OWNER is listed in ADMIN_EMAILS. */
@Component
public class AdminAccounts {

    private final AdminProperties admin;
    private final UserRepository users;

    public AdminAccounts(AdminProperties admin, UserRepository users) {
        this.admin = admin;
        this.users = users;
    }

    public boolean isAdminAccount(Clinic clinic) {
        if (clinic.isDemo() || admin.normalizedEmails().isEmpty()) {
            return false;
        }
        return users.findByClinicIdOrderById(clinic.getId()).stream()
                .anyMatch(user -> admin.isAdminAccount(user.getRole(), clinic.isDemo(), user.getEmail()));
    }
}
