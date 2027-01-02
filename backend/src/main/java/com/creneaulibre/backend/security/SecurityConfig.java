package com.creneaulibre.backend.security;

import com.creneaulibre.backend.ratelimit.RateLimiter;
import jakarta.servlet.DispatcherType;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

@Configuration
@EnableConfigurationProperties(AdminProperties.class)
class SecurityConfig {

    private final ApiErrorWriter errors;
    private final CurrentUserJwtConverter currentUser;

    SecurityConfig(ApiErrorWriter errors, CurrentUserJwtConverter currentUser) {
        this.errors = errors;
        this.currentUser = currentUser;
    }

    /** Public routes: the Authorization header and the session cookie are ignored there, even if they are stale. */
    @Bean
    @Order(1)
    SecurityFilterChain publicApi(HttpSecurity http) throws Exception {
        return stateless(http)
                .securityMatchers(matchers -> matchers
                        .requestMatchers(HttpMethod.GET, "/api/health")
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/demo", "/api/auth/login",
                                "/api/auth/logout", "/api/webhooks/stripe", "/api/webhooks/twilio/sms", "/api/webhooks/twilio/status")
                        .requestMatchers("/api/public/**"))
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .build();
    }

    /**
     * Admin routes: AdminAccessFilter answers 401 without a session, and 404 to the other callers who are not
     * administrators. There is deliberately no oauth2ResourceServer here, as it would answer an invalid JWT with a 401
     * even with a valid X-Admin-Token. AdminRateLimitFilter comes first, and counts the requests whatever their answer.
     */
    @Bean
    @Order(2)
    SecurityFilterChain adminApi(HttpSecurity http, AdminAuthorizer authorizer, RateLimiter limiter,
            @Value("${app.rate-limit.enabled:true}") boolean rateLimited,
            @Value("${app.rate-limit.admin-requests-per-minute:30}") int requestsPerMinute) throws Exception {
        stateless(http)
                .securityMatcher("/api/admin/**")
                .addFilterBefore(new AdminAccessFilter(authorizer, unauthorized(), errors), AuthorizationFilter.class)
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll());
        if (rateLimited) {
            http.addFilterBefore(
                    new AdminRateLimitFilter(limiter, requestsPerMinute, errors), AdminAccessFilter.class);
        }
        return http.build();
    }

    /**
     * Everything else requires a valid JWT, from the Authorization header or the session cookie, whose user still
     * exists, and {clinicId} must be the clinic of that JWT. Billing changes, team management, the contact info
     * of the clinic, the rotation of the calendar link and the audit log also require the current role of the user to
     * be OWNER; all other routes of the clinic are open to STAFF.
     */
    @Bean
    @Order(3)
    SecurityFilterChain protectedApi(HttpSecurity http) throws Exception {
        AuthenticationEntryPoint unauthorized = unauthorized();
        AccessDeniedHandler forbidden = (request, response, e) ->
                errors.write(new ServletServerHttpResponse(response), HttpStatus.FORBIDDEN, "FORBIDDEN",
                        "Vous n'avez pas les droits nécessaires pour cette opération.");
        return stateless(http)
                .authorizeHttpRequests(requests -> requests
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/clinics/{clinicId}/billing/checkout",
                                "/api/clinics/{clinicId}/billing/portal",
                                "/api/clinics/{clinicId}/calendar/rotate-token",
                                "/api/clinics/{clinicId}/staff/**").access(ownerOfClinic())
                        .requestMatchers(HttpMethod.DELETE, "/api/clinics/{clinicId}/staff/**").access(ownerOfClinic())
                        .requestMatchers(HttpMethod.PATCH, "/api/clinics/{clinicId}/contact").access(ownerOfClinic())
                        // Any method: the log is read-only, and only for owners.
                        .requestMatchers("/api/v1/audit-logs", "/api/v1/audit-logs/**").access(owner())
                        .requestMatchers("/api/clinics/{clinicId}/**").access(sameClinic())
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .bearerTokenResolver(new HeaderOrCookieTokenResolver())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(currentUser))
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .build();
    }

    /** The 401 of all the routes that require a session. */
    private AuthenticationEntryPoint unauthorized() {
        return (request, response, e) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            errors.write(new ServletServerHttpResponse(response), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                    "Authentification requise : jeton absent, invalide ou expiré.");
        };
    }

    /**
     * No CSRF token is needed despite the session cookie: SameSite=Lax keeps it out of cross-site POST, PUT, PATCH and
     * DELETE requests, and the corsFilter bean, which also answers preflights, refuses any request from an origin that
     * is not allowed.
     */
    private static HttpSecurity stateless(HttpSecurity http) throws Exception {
        return http
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
    }

    private static AuthorizationManager<RequestAuthorizationContext> sameClinic() {
        return (authentication, context) ->
                new AuthorizationDecision(isOfClinic(authentication.get(), context));
    }

    private static AuthorizationManager<RequestAuthorizationContext> ownerOfClinic() {
        return (authentication, context) -> new AuthorizationDecision(
                isOfClinic(authentication.get(), context) && TokenService.isOwner(authentication.get()));
    }

    /** For the routes without {clinicId}, which must use the clinic of the token. */
    private static AuthorizationManager<RequestAuthorizationContext> owner() {
        return (authentication, context) -> new AuthorizationDecision(
                authentication.get() instanceof JwtAuthenticationToken jwt && TokenService.isOwner(jwt));
    }

    private static boolean isOfClinic(Authentication authentication, RequestAuthorizationContext context) {
        return authentication instanceof JwtAuthenticationToken jwt
                && jwt.getToken().getClaim(TokenService.CLINIC_ID_CLAIM) instanceof Number clinicId
                && clinicId.toString().equals(context.getVariables().get("clinicId"));
    }

    /** Utilisé par http.cors() grâce à son nom, « corsFilter ». */
    @Bean
    CorsFilter corsFilter(@Value("${app.cors.allowed-origins}") List<String> allowedOrigins) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", corsConfiguration(allowedOrigins));

        CorsFilter filter = new CorsFilter(source);
        filter.setCorsProcessor(new DefaultCorsProcessor() {
            @Override
            protected void rejectRequest(ServerHttpResponse response) throws IOException {
                errors.write(response, HttpStatus.FORBIDDEN, "CORS_REJECTED", "Origine ou requête CORS non autorisée.");
            }
        });
        return filter;
    }

    /** Allows credentials, that is the session cookie; hence no wildcard, which would open the API to any site. */
    static CorsConfiguration corsConfiguration(List<String> allowedOrigins) {
        if (allowedOrigins.stream().anyMatch(origin -> origin.contains("*"))) {
            throw new IllegalArgumentException(
                    "CORS_ALLOWED_ORIGINS must list explicit origins, such as https://app.example.com, without \"*\"");
        }
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(allowedOrigins);
        cors.setAllowCredentials(true);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, HttpHeaders.ACCEPT,
                AdminAuthorizer.TOKEN_HEADER));
        cors.setExposedHeaders(List.of(HttpHeaders.RETRY_AFTER));
        cors.setMaxAge(Duration.ofHours(1));
        return cors;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
