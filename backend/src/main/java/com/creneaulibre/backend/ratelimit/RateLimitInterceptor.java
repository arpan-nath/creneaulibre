package com.creneaulibre.backend.ratelimit;

import com.creneaulibre.backend.service.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.function.Function;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;

/** Refuses the POST requests beyond the limit of their key (see {@link RateLimitKeys}), before their body is read. */
class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiter limiter;
    private final String rule;
    private final int limit;
    private final Function<HttpServletRequest, String> key;

    RateLimitInterceptor(RateLimiter limiter, String rule, int limit, Function<HttpServletRequest, String> key) {
        this.limiter = limiter;
        this.rule = rule;
        this.limit = limit;
        this.key = key;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!"POST".equals(request.getMethod())) {
            return true;
        }
        long retryAfter = limiter.tryAcquire(rule, key.apply(request), limit);
        if (retryAfter > 0) {
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS",
                    RateLimiter.refusalMessage(retryAfter));
        }
        return true;
    }
}
