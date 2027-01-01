package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.config.FatalErrorShutdown;
import com.creneaulibre.backend.config.RecordingExit;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Spring MVC wraps the Error of a controller in a ServletException, which GlobalExceptionHandler answers. */
@ExtendWith(OutputCaptureExtension.class)
class FatalErrorInRequestTest {

    @RestController
    static class Failing {

        @GetMapping("/error-of-the-jvm")
        void error() {
            throw new StackOverflowError("Refused: Marie, +15145550199");
        }

        @GetMapping("/exception")
        void exception() {
            throw new IllegalStateException("Refused: Marie, +15145550199");
        }
    }

    private final RecordingExit exit = new RecordingExit(false);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Failing())
            .setControllerAdvice(new GlobalExceptionHandler(
                    new FatalErrorShutdown(mock(ApplicationContext.class), exit, Duration.ofMinutes(1))))
            .build();

    @Test
    void anErrorIsAnsweredThenShutsDown(CapturedOutput output) throws Exception {
        String errorStream = output.getErr();

        mvc.perform(get("/error-of-the-jvm")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));

        exit.awaitCalls("close 1", "exit 1");
        assertThat(StringUtils.countOccurrencesOf(output.getAll(), "java.lang.StackOverflowError")).isEqualTo(1);
        assertThat(output).doesNotContain("Refused", "Marie", "+15145550199");
        assertThat(output.getErr()).isEqualTo(errorStream);
    }

    @Test
    void anExceptionDoesNotShutDown(CapturedOutput output) throws Exception {
        mvc.perform(get("/exception")).andExpect(status().isInternalServerError());

        assertThat(exit.calls()).isEmpty();
        assertThat(output).contains("java.lang.IllegalStateException").doesNotContain("Refused", "Marie");
    }
}
