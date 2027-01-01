package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.config.ApplicationExit;
import com.creneaulibre.backend.config.RecordingExit;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.context.annotation.Bean;

/**
 * JdkClientHttpRequest wraps an Error of the HTTP client in an IOException, then RestClient in an exception. Its own
 * context, and a single test: the application only shuts down once.
 */
@ExtendWith(OutputCaptureExtension.class)
class StripeErrorShutdownTest extends StripeApiTestSupport {

    private static final String SECRET = "Refused: admin@rosemont.ca";

    @TestConfiguration
    static class FailingHttpClient {

        @Bean
        RestClientCustomizer failsWithAnError() {
            return builder -> builder.requestInterceptor((request, body, execution) -> {
                // With a cause of its own: the Error itself must be found, not the end of the chain.
                throw new IOException(SECRET, new ExceptionInInitializerError(new IllegalStateException(SECRET)));
            });
        }
    }

    @Autowired
    private ApplicationExit exit;

    @Test
    void anErrorOfTheHttpClientShutsDownInsteadOfA502(CapturedOutput output) throws Exception {
        postAs(clinic.token(), clinic.path("/billing/checkout"), "{\"plan\": \"SOLO\"}")
                .andExpect(error(500, "INTERNAL_ERROR"));

        ((RecordingExit) exit).awaitCalls("close 1", "exit 1");
        assertThat(CALLS).isEmpty();
        assertThat(output).contains("Error in a request: the application shuts down",
                "java.lang.ExceptionInInitializerError").doesNotContain(SECRET);
    }
}
