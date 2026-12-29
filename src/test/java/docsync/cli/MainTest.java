package docsync.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.domain.security.StartupSetting;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class MainTest {

    @Test
    void invalidArgumentsReturnExitCodeTwo() {
        assertEquals(2, Main.run(new String[] {"--repo", "repo", "--issue", "DOCS-1", "--publish"},
                Map.of(), Map.of()));
    }

    @Test
    void plausibleEnvironmentFlagsDoNotTurnOnApply() {
        assertEquals(0, Main.run(
                new String[] {"--repo", "repo", "--issue", "DOCS-1"},
                Map.of(), Map.of("DOC_SYNC_APPLY", "true")));
    }

    @Test
    void startupRefusalNamesSettingWithoutPrintingItsValue() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream original = System.err;
        int exitCode;
        try (PrintStream captured = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            System.setErr(captured);
            exitCode = Main.run(
                    new String[] {"--repo", "repo", "--issue", "DOCS-1"},
                    Map.of(StartupSetting.TLS_DEBUG.propertyName(), "SYNTHETIC-SECRET-VALUE"),
                    Map.of());
        } finally {
            System.setErr(original);
        }

        String message = output.toString(StandardCharsets.UTF_8);
        assertEquals(2, exitCode);
        assertTrue(message.contains(StartupSetting.TLS_DEBUG.propertyName()));
        assertFalse(message.contains("SYNTHETIC-SECRET-VALUE"));
    }

    @Test
    void uncaughtExceptionExitsSeventyWithoutPrintingTheException() throws Exception {
        String javaExecutableName = System.getProperty("os.name").toLowerCase().contains("windows")
                ? "java.exe" : "java";
        Path javaExecutable = Path.of(System.getProperty("java.home"), "bin", javaExecutableName);
        String classpath = System.getProperty(
                "surefire.test.class.path", System.getProperty("java.class.path"));
        ProcessBuilder builder = new ProcessBuilder(javaExecutable.toString(),
                "-cp", classpath, UncaughtExceptionProbe.class.getName());
        builder.environment().remove("JAVA_TOOL_OPTIONS");
        builder.environment().remove("JDK_JAVA_OPTIONS");

        Process process = builder.redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new AssertionError("Uncaught-exception probe did not exit");
        }

        assertEquals(70, process.exitValue());
        assertTrue(output.isBlank());
        assertFalse(output.contains("SYNTHETIC-UNCAUGHT-CANARY"));
    }
}
