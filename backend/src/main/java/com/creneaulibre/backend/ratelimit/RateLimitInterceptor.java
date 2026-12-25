package com.creneaulibre.backend.ratelimit;

import com.creneaulibre.backend.service.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Refuses the POST requests of a client address beyond the limit, before their body is read.
 *
 * <p>The address is {@link HttpServletRequest#getRemoteAddr()}: that of the TCP connection, which cannot be forged.
 * X-Forwarded-For is deliberately not read here, because any client can send it. Behind a reverse proxy, all clients
 * would therefore share the address of the proxy: set SERVER_FORWARD_HEADERS_STRATEGY=native, and Tomcat then replaces
 * the remote address by the forwarded one, only when the connection comes from a proxy in a private network.
 */
class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiter limiter;
    private final String rule;
    private final int limit;

    RateLimitInterceptor(RateLimiter limiter, String rule, int limit) {
        this.limiter = limiter;
        this.rule = rule;
        this.limit = limit;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!"POST".equals(request.getMethod())) {
            return true;
        }
        long retryAfter = limiter.tryAcquire(rule, request.getRemoteAddr(), limit);
        if (retryAfter > 0) {
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS",
                    "Trop de requêtes. Veuillez réessayer dans " + retryAfter + " s.");
        }
        return true;
    }
}
