package com.creneaulibre.backend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Only lets the administrators reach the admin routes. Requests without any credential get the usual 401; the others,
 * the 404 of an unknown route. A filter rather than a check in the controllers, so that Spring MVC cannot reveal a
 * route first, for example with a 405.
 *
 * <p>Not a bean: Spring Boot would also apply it to all the other routes.
 */
class AdminAccessFilter extends OncePerRequestFilter {

    private final AdminAuthorizer authorizer;
    private final AuthenticationEntryPoint unauthorized;
    private final ApiErrorWriter errors;

    AdminAccessFilter(AdminAuthorizer authorizer, AuthenticationEntryPoint unauthorized, ApiErrorWriter errors) {
        this.authorizer = authorizer;
        this.unauthorized = unauthorized;
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        switch (authorizer.decide(request)) {
            case ALLOW -> chain.doFilter(request, response);
            case UNAUTHORIZED -> unauthorized.commence(request, response,
                    new InsufficientAuthenticationException("No valid session"));
            // Same body as the 404 of an unknown route.
            case NOT_FOUND -> errors.write(new ServletServerHttpResponse(response), HttpStatus.NOT_FOUND, "NOT_FOUND",
                    "Ressource introuvable.");
        }
    }
}
