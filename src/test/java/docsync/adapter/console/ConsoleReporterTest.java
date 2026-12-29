package docsync.adapter.console;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.domain.ChangeReport;
import docsync.domain.FailureKind;
import docsync.domain.IssueKey;
import docsync.domain.NoOpReason;
import docsync.domain.RedactedText;
import docsync.domain.RepoPath;
import docsync.domain.SyncOutcome;
import docsync.domain.Violation;
import docsync.domain.markers.DocumentLayout;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ConsoleReporterTest {

    @Test
    void reportsPreviewWithLayoutAndBytePreservationDetails() {
        String output = capture(new SyncOutcome.Preview(report("safe diff")));

        assertTrue(output.contains("Preview for DOCS-12 at docs"));
        assertTrue(output.contains("Line endings: CRLF"));
        assertTrue(output.contains("final newline: absent"));
        assertTrue(output.contains("outside bytes unchanged: yes"));
        assertTrue(output.contains("safe diff"));
    }

    @Test
    void reportsAppliedOutcomeWithSameChangeSummary() {
        String output = capture(new SyncOutcome.Applied(report("safe applied diff")));

        assertTrue(output.contains("Applied for DOCS-12"));
        assertTrue(output.contains("outside bytes unchanged: yes"));
        assertTrue(output.contains("safe applied diff"));
    }

    @Test
    void reportsNoOpAndFailureKindsWithoutDiagnosticValues() {
        assertTrue(capture(new SyncOutcome.NoOp(NoOpReason.NO_MARKED_FILES))
                .contains("Nothing to sync: NO_MARKED_FILES."));
        assertTrue(capture(new SyncOutcome.NotFoundOrForbidden(IssueKey.of("DOCS-12"), 404))
                .contains("not found or not permitted"));
        assertTrue(capture(new SyncOutcome.AuthenticationFailed(Optional.of(IssueKey.of("DOCS-12"))))
                .contains("status 401"));
        assertTrue(capture(new SyncOutcome.TransportFailed(
                FailureKind.TIMEOUT, 2, Optional.of(IssueKey.of("DOCS-12"))))
                .contains("TIMEOUT, attempts 2"));

        String canary = "SYNTHETIC-REPORT-CANARY";
        String validation = capture(new SyncOutcome.ValidationFailed(
                List.of(new Violation(Violation.Code.SECRET_FOUND, canary)),
                Optional.of(IssueKey.of("DOCS-12"))));
        String writeFailure = capture(new SyncOutcome.WriteFailed(
                RepoPath.of("docs/issue.md"), RedactedText.fromRedactor(canary)));

        assertTrue(validation.contains("SECRET_FOUND"));
        assertTrue(writeFailure.contains("Document write failed"));
        assertFalse(validation.contains(canary));
        assertFalse(writeFailure.contains(canary));
    }

    @Test
    void reportsUnexpectedErrorsWithoutExceptionDetails() {
        String output = capture(new SyncOutcome.UnexpectedError());

        assertTrue(output.contains("status 70"));
        assertFalse(output.contains("SYNTHETIC-"));
    }

    private static ChangeReport report(String diff) {
        return new ChangeReport(RedactedText.fromRedactor(diff), IssueKey.of("DOCS-12"),
                RepoPath.of("docs/issue.md"), DocumentLayout.LineEnding.CRLF, false, true,
                "content changed");
    }

    private static String capture(SyncOutcome outcome) {
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PrintStream captured = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            System.setOut(captured);
            System.setErr(captured);
            new ConsoleReporter().report(outcome);
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }
}
