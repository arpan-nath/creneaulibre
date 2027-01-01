package com.creneaulibre.backend.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.function.Function;
import org.springframework.web.servlet.HandlerMapping;

/** What the requests are counted by. */
final class RateLimitKeys {

    /**
     * Address of the TCP connection, which cannot be forged. X-Forwarded-For is deliberately not read here, because any
     * client can send it. Behind a reverse proxy, all clients would therefore share the address of the proxy: set
     * SERVER_FORWARD_HEADERS_STRATEGY=native, and Tomcat then replaces the remote address by the forwarded one, only
     * when the connection comes from a proxy in a private network.
     */
    static final Function<HttpServletRequest, String> CLIENT_ADDRESS = HttpServletRequest::getRemoteAddr;

    private RateLimitKeys() {
    }

    /**
     * Variable of the path, decoded by Spring MVC like for the controller. Hashed, so that long values do not fill the
     * memory, and that no secret stays in it. Falls back to the address if there is no such variable.
     */
    static Function<HttpServletRequest, String> hashedPathVariable(String name) {
        return request -> request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE)
                        instanceof Map<?, ?> variables && variables.get(name) instanceof String value
                ? sha256(value) : CLIENT_ADDRESS.apply(request);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform supports SHA-256", e);
        }
    }
}
