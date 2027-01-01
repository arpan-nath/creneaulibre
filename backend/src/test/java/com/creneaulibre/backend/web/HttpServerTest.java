package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.config.RecordingExit;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** Vrai serveur Tomcat : MockMvc ne passe pas par /error, où aboutissent les erreurs levées par les filtres. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "CORS_ALLOWED_ORIGINS=https://a.example, https://b.example")
@ActiveProfiles("test")
@Import(RecordingExit.Config.class)
class HttpServerTest {

    @LocalServerPort
    private int port;

    @Test
    void answersOverHttp() throws Exception {
        HttpResponse<String> response = get("/api/health");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"status\":\"ok\"}");
    }

    @Test
    void urlsRejectedByTheSecurityFirewallUseTheContractFormat() throws Exception {
        HttpResponse<String> response = get("/api//clinics/1/slots");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).isEqualTo("{\"code\":\"BAD_REQUEST\",\"message\":\"Requête invalide.\"}");
    }

    @Test
    void theErrorPageIsNotAnEntryPoint() throws Exception {
        assertThat(get("/error").statusCode()).isEqualTo(401);
    }

    @Test
    void allowedOriginsComeFromTheEnvironment() throws Exception {
        assertThat(get("/api/health", "Origin", "https://a.example").statusCode()).isEqualTo(200);
        assertThat(get("/api/health", "Origin", "https://b.example").statusCode()).isEqualTo(200);
        assertThat(get("/api/health", "Origin", "http://localhost:3000").statusCode()).isEqualTo(403);
    }

    private HttpResponse<String> get(String path, String... headers) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
            if (headers.length > 0) {
                request.headers(headers);
            }
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
