package com.creneaulibre.backend.security;

import com.creneaulibre.backend.domain.ContactNormalizer;
import com.creneaulibre.backend.domain.UserRole;
import com.creneaulibre.backend.repository.AdminStatsRepository;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Warns at startup about the admin settings that have no effect, without ever logging an email or the token. */
@Component
class AdminSettingsCheck {

    private static final Logger log = LoggerFactory.getLogger(AdminSettingsCheck.class);

    private final AdminProperties admin;
    private final AdminStatsRepository repository;

    AdminSettingsCheck(AdminProperties admin, AdminStatsRepository repository) {
        this.admin = admin;
        this.repository = repository;
    }

    @EventListener(ApplicationReadyEvent.class)
    void warnAboutIgnoredSettings() {
        if (admin.isTokenTooShort()) {
            log.warn("ADMIN_STATS_TOKEN is ignored: it must have at least {} characters",
                    AdminProperties.MIN_TOKEN_LENGTH);
        }
        List<String> entries = admin.emailEntries();
        if (entries.isEmpty()) {
            return;
        }
        // Compared again here, as the database may match more emails, for example if it ignores the accents.
        Set<String> owners = repository.findOwnersByEmails(admin.normalizedEmails()).stream()
                .filter(owner -> admin.isAdminAccount(UserRole.OWNER, false, owner.email()))
                .map(owner -> ContactNormalizer.lowerCaseEmail(owner.email()))
                .collect(Collectors.toSet());
        for (int i = 0; i < entries.size(); i++) {
            if (!owners.contains(entries.get(i))) {
                log.warn("ADMIN_EMAILS entry #{} gives no access: it matches no OWNER of a non-demo clinic. If it has "
                        + "no account at all, remove it: whoever registers it would become an administrator", i + 1);
            }
        }
    }
}
