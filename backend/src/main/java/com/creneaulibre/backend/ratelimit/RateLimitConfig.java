package com.creneaulibre.backend.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Requests allowed per minute and per client address, or per token to unsubscribe. Each path has its own counter. The
 * admin routes are limited by AdminRateLimitFilter instead, in the security filters.
 */
@Configuration
@ConditionalOnProperty(name = "app.rate-limit.enabled", matchIfMissing = true)
class RateLimitConfig implements WebMvcConfigurer {

    private final RateLimiter limiter;

    RateLimitConfig(RateLimiter limiter) {
        this.limiter = limiter;
    }

    /** Same path patterns as the controllers: there is no spelling of a URL that reaches one but not the other. */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        limit(registry, "/api/public/clinics/{slug}/waitlist", 10);
        limit(registry, "/api/auth/login", 15);
        limit(registry, "/api/auth/register", 15);
        limit(registry, "/api/auth/demo", 15);
        limit(registry, "/api/public/invitations/{token}/accept", 15);
        limit(registry, "/api/public/offers/{token}/claim", 20);
        // Mail providers send the one-click requests of many patients from a few addresses.
        limit(registry, "/api/public/unsubscribe/{token}", 20, RateLimitKeys.hashedPathVariable("token"));
    }

    private void limit(InterceptorRegistry registry, String pattern, int requestsPerMinute) {
        limit(registry, pattern, requestsPerMinute, RateLimitKeys.CLIENT_ADDRESS);
    }

    private void limit(InterceptorRegistry registry, String pattern, int requestsPerMinute,
            Function<HttpServletRequest, String> key) {
        registry.addInterceptor(new RateLimitInterceptor(limiter, pattern, requestsPerMinute, key))
                .addPathPatterns(pattern);
    }
}
