package com.creneaulibre.backend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Answers everyone but the administrators as if the admin routes did not exist. A filter rather than a check in the
 * controllers, so that Spring MVC cannot reveal a route first, for example with a 405.
 *
 * <p>Not a bean: Spring Boot would also apply it to all the other routes.
 */
class AdminAccessFilter extends OncePerRequestFilter {

    private final AdminAuthorizer authorizer;
    private final ApiErrorWriter errors;

    AdminAccessFilter(AdminAuthorizer authorizer, ApiErrorWriter errors) {
        this.authorizer = authorizer;
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (authorizer.isAdmin(request)) {
            chain.doFilter(request, response);
        } else {
            // Same body as the 404 of an unknown route.
            errors.write(new ServletServerHttpResponse(response), HttpStatus.NOT_FOUND, "NOT_FOUND",
                    "Ressource introuvable.");
        }
    }
}
