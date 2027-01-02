package com.creneaulibre.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.config.ApplicationExit;
import com.creneaulibre.backend.config.FatalErrorShutdown;
import com.creneaulibre.backend.config.RecordingExit;
import com.creneaulibre.backend.config.SystemExit;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.support.GenericApplicationContext;

/** Guard: an Error ends the JVM in production, and can never end the JVM of the tests. */
@IntegrationTest
class TestJvmExitGuardTest {

    private static final Pattern ENDS_THE_JVM = Pattern.compile("System\\s*\\.\\s*exit\\s*\\(|System::exit|getRuntime\\("
            + "|import\\s+static\\s+java\\s*\\.\\s*lang\\s*\\.\\s*(System|Runtime)\\s*\\.\\s*(exit|halt|getRuntime|\\*)");
    private static final Pattern REAL_EXIT =
            Pattern.compile(ENDS_THE_JVM + "|SystemExit|BackendApplication\\s*(\\.|::)\\s*main|[uU]seMainMethod");

    @Autowired
    private List<ApplicationExit> exits;

    @Test
    void theContextOfTheTestsOnlyHasAFake() {
        assertThat(exits).singleElement().isInstanceOf(RecordingExit.class);
    }

    /** Nothing falls back to the real one: a test that forgets the fake fails at once, without ending the JVM. */
    @Test
    void withoutAFakeTheContextDoesNotStart() {
        new ApplicationContextRunner().withUserConfiguration(FatalErrorShutdown.class).run(context ->
                assertThat(context).getFailure().hasMessageContaining(ApplicationExit.class.getName()));
    }

    /** In an empty context: nothing here can call it. */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void theRealApplicationReallyExits() {
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            for (ApplicationContextInitializer initializer : BackendApplication.application().getInitializers()) {
                if (initializer.getClass().getName().startsWith("com.creneaulibre.")) {
                    initializer.initialize(context);
                }
            }
            context.refresh();
            assertThat(context.getBean(ApplicationExit.class)).isExactlyInstanceOf(SystemExit.class);
        }
    }

    @Test
    void noTestRefersToTheRealExit() throws IOException {
        assertThat(filesMatching("src/test/java", REAL_EXIT)).containsExactly("TestJvmExitGuardTest.java");
        assertThat(filesMatching("src/main/java", ENDS_THE_JVM)).containsExactly("SystemExit.java");
    }

    /** An exit imported statically is called as exit(1), without System. */
    @Test
    void detectsExitsImportedStatically() {
        // Built from parts: this file already names the real exit, and the pieces are never called.
        String prefix = "import " + "static java.lang.";
        for (String imported : java.util.List.of(
                "System.exit;", "System.*;", "Runtime.getRuntime;", "Runtime.*;", "System . exit ;")) {
            String source = prefix + imported + "\nclass Example { void end() { exit(1); } }";
            assertThat(ENDS_THE_JVM.matcher(source).find()).as(imported).isTrue();
            assertThat(REAL_EXIT.matcher(source).find()).as(imported).isTrue();
        }
        assertThat(ENDS_THE_JVM.matcher("import static org.junit.jupiter.api.Assertions.assertEquals;").find()).isFalse();
        assertThat(ENDS_THE_JVM.matcher(prefix + "System.lineSeparator;").find()).isFalse();
    }

    private static List<String> filesMatching(String directory, Pattern pattern) throws IOException {
        try (Stream<Path> files = Files.walk(Path.of(directory))) {
            List<String> matching = new ArrayList<>();
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                if (pattern.matcher(Files.readString(file)).find()) {
                    matching.add(file.getFileName().toString());
                }
            }
            return matching;
        }
    }
}
