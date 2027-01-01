package com.creneaulibre.backend.notification;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;

/**
 * The {@code StatusCallback} sent with each SMS to Twilio: {@code APP_API_PUBLIC_BASE_URL} followed by
 * {@code /api/webhooks/twilio/status}, with the connection overrides that make Twilio retry a callback that failed.
 *
 * <p>Only for a public {@code https://} address: Twilio cannot reach a local address, and a callback over {@code http://}
 * would be signed and sent in clear. Otherwise no {@code StatusCallback} is sent.
 *
 * @see <a href="https://www.twilio.com/docs/usage/webhooks/webhooks-connection-overrides">Webhook connection overrides</a>
 */
final class TwilioStatusCallback {

    static final String PATH = "/api/webhooks/twilio/status";

    /**
     * {@code rc=3}: up to 3 retries. {@code rp=ct,rt,5xx}: on a connection failure, a read timeout, or a 5xx answer, such
     * as the 503 of a busy database. In the fragment, which Twilio does not include in the signature.
     */
    static final String OVERRIDES = "#rc=3&rp=ct,rt,5xx";

    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "0.0.0.0", "::1", "[::1]");

    private TwilioStatusCallback() {
    }

    /** @return the URL with its overrides, or "" if no callback must be asked */
    static String urlFor(String apiBaseUrl) {
        String base = apiBaseUrl == null ? "" : apiBaseUrl.strip().replaceAll("/+$", "");
        if (base.isEmpty()) {
            return "";
        }
        URI uri;
        try {
            uri = new URI(base);
        } catch (URISyntaxException e) {
            return "";
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || isLocal(uri.getHost())) {
            return "";
        }
        return base + PATH + OVERRIDES;
    }

    private static boolean isLocal(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        return LOCAL_HOSTS.contains(lower) || lower.endsWith(".localhost") || lower.startsWith("127.");
    }
}
