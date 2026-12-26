package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.AuditLogPageResponse;
import com.creneaulibre.backend.security.TokenService;
import com.creneaulibre.backend.service.ApiException;
import com.creneaulibre.backend.service.AuditService;
import java.time.DateTimeException;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only: the logs are written by the operations themselves. The OWNER role is checked beforehand by SecurityConfig;
 * the clinic is always the one of the token.
 */
@RestController
@RequestMapping("/api/v1/audit-logs")
public class AuditLogController {

    private static final int MAX_SIZE = 100;

    /** Range of dates supported by MySQL. */
    private static final Instant MIN_DATE = Instant.parse("1000-01-01T00:00:00Z");
    private static final Instant MAX_DATE = Instant.parse("9999-12-31T23:59:59Z");

    private final AuditService audit;

    public AuditLogController(AuditService audit) {
        this.audit = audit;
    }

    /**
     * The numbers and dates are parsed here to answer BAD_REQUEST, as documented for this route, instead of the usual
     * INVALID_PARAMETER.
     *
     * @param from ISO-8601 instant, inclusive
     * @param to ISO-8601 instant, inclusive
     * @param size reduced to 100 if it is larger
     */
    @GetMapping
    public AuditLogPageResponse list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "0") String page,
            @RequestParam(defaultValue = "25") String size) {
        int limit = (int) Math.min(number("size", size, 1), MAX_SIZE);
        long index = number("page", page, 0);
        // The position of the first log must fit in an int.
        if (index > Integer.MAX_VALUE / limit) {
            throw invalid("page");
        }
        return audit.search(TokenService.clinicId(jwt), blankToNull(action), blankToNull(entityType),
                date("from", from), date("to", to), (int) index, limit);
    }

    private static long number(String name, String value, long min) {
        try {
            long number = Long.parseLong(value);
            if (number >= min) {
                return number;
            }
        } catch (NumberFormatException e) {
            // Refused below.
        }
        throw invalid(name);
    }

    private static Instant date(String name, String value) {
        if (blankToNull(value) == null) {
            return null;
        }
        try {
            Instant date = Instant.parse(value);
            if (!date.isBefore(MIN_DATE) && !date.isAfter(MAX_DATE)) {
                return date;
            }
        } catch (DateTimeException e) {
            // Refused below.
        }
        throw invalid(name);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static ApiException invalid(String name) {
        return new ApiException(HttpStatus.BAD_REQUEST, "BAD_REQUEST",
                "Valeur invalide pour le paramètre « " + name + " ».");
    }
}
