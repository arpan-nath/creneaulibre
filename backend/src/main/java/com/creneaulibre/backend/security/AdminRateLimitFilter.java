package com.creneaulibre.backend.security;

import com.creneaulibre.backend.ratelimit.RateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limits the requests of each client address to the admin routes, all paths and methods together, before
 * AdminAccessFilter examines their credentials: beyond the limit, the answer says nothing about them. The interceptors
 * of RateLimitConfig would come too late, as AdminAccessFilter answers before Spring MVC.
 *
 * <p>The address is the one of the TCP connection, as for the other limited routes. Not a bean: Spring Boot would also
 * apply it to all the other routes.
 */
class AdminRateLimitFilter extends OncePerRequestFilter {

    private static final String RULE = "/api/admin/**";

    private final RateLimiter limiter;
    private final int requestsPerMinute;
    private final ApiErrorWriter errors;

    AdminRateLimitFilter(RateLimiter limiter, int requestsPerMinute, ApiErrorWriter errors) {
        if (requestsPerMinute < 1) {
            throw new IllegalArgumentException("ADMIN_RATE_LIMIT_PER_MINUTE must be at least 1");
        }
        this.limiter = limiter;
        this.requestsPerMinute = requestsPerMinute;
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long retryAfter = limiter.tryAcquire(RULE, request.getRemoteAddr(), requestsPerMinute);
        if (retryAfter > 0) {
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
            errors.write(new ServletServerHttpResponse(response), HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS",
                    RateLimiter.refusalMessage(retryAfter));
            return;
        }
        chain.doFilter(request, response);
    }
}
