package docsync.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CoreTypesTest {

    @Test
    void outcomeVariantsMapToDocumentedExitCodes() {
        ChangeReport report = new ChangeReport(RedactedText.fromRedactor("safe"),
                IssueKey.of("DOCS-1"), RepoPath.of("docs/issue.md"),
                docsync.domain.markers.DocumentLayout.LineEnding.LF, true, true, "section updated");
        List<OutcomeCase> cases = List.of(
                new OutcomeCase(new SyncOutcome.Preview(report), 0),
                new OutcomeCase(new SyncOutcome.Applied(report), 0),
                new OutcomeCase(new SyncOutcome.NoOp(NoOpReason.EMPTY_REPOSITORY), 0),
                new OutcomeCase(new SyncOutcome.NoOp(NoOpReason.NO_MARKED_FILES), 0),
                new OutcomeCase(new SyncOutcome.NoOp(NoOpReason.UNCHANGED), 0),
                new OutcomeCase(new SyncOutcome.ValidationFailed(List.of(
                        new Violation(Violation.Code.INVALID_ARGUMENT, "invalid"))), 2),
                new OutcomeCase(new SyncOutcome.NotFoundOrForbidden(IssueKey.of("DOCS-1"), 404), 3),
                new OutcomeCase(new SyncOutcome.AuthenticationFailed(), 4),
                new OutcomeCase(new SyncOutcome.TransportFailed(FailureKind.TIMEOUT, 1), 5),
                new OutcomeCase(new SyncOutcome.WriteFailed(RepoPath.of("doc.md"),
                        RedactedText.fromRedactor("safe")), 6),
                new OutcomeCase(new SyncOutcome.UnexpectedError(), 70));

        for (OutcomeCase testCase : cases) {
            assertEquals(testCase.exitCode(), testCase.outcome().exitCode());
        }
    }

    @ParameterizedTest
    @CsvSource({"DOC-1", "DOCS_2-7", "A1B-001"})
    void acceptsValidIssueKeys(String value) {
        assertEquals(value, IssueKey.of(value).value());
    }

    @ParameterizedTest
    @CsvSource({"DOC", "doc-1", "DOC-0x", "A-1", "DOC-1-extra"})
    void rejectsInvalidIssueKeys(String value) {
        assertThrows(InvalidValueException.class, () -> IssueKey.of(value));
    }

    @ParameterizedTest
    @CsvSource({"docs/REQ-1.md", "notes.md"})
    void acceptsValidRepositoryPaths(String value) {
        assertEquals(value, RepoPath.of(value).toString().replace('\\', '/'));
    }

    @ParameterizedTest
    @CsvSource({"../outside.md", "docs/../outside.md", "C:\\\\outside.md", "/outside.md"})
    void rejectsInvalidRepositoryPaths(String value) {
        assertThrows(InvalidValueException.class, () -> RepoPath.of(value));
    }

    private record OutcomeCase(SyncOutcome outcome, int exitCode) {
    }
}
