package docsync.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.adapter.fs.FileSystemRepository;
import docsync.domain.FailureKind;
import docsync.domain.IssueKey;
import docsync.domain.JiraFetchResult;
import docsync.domain.MarkerPair;
import docsync.domain.NoOpReason;
import docsync.domain.SyncOutcome;
import docsync.domain.SyncRequest;
import docsync.domain.Violation;
import docsync.domain.issue.JiraIssue;
import docsync.domain.redact.LayeredRedactor;
import docsync.domain.render.SectionRenderer;
import docsync.testsupport.FakeJiraReader;
import docsync.testsupport.TestSecrets;
import docsync.testsupport.TreeSnapshot;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SyncServiceTest {

    private static final IssueKey KEY = IssueKey.of("DOCS-12");
    private static final MarkerPair MARKERS =
            new MarkerPair("<!-- doc-sync:start -->", "<!-- doc-sync:end -->");
    private static final JiraIssue ISSUE = new JiraIssue(KEY, "A summary", "Open",
            "A safe description.", Optional.of("Story"), Optional.of("A criterion."));

    @TempDir
    Path temporaryDirectory;

    @Test
    void previewsMarkedDocumentAndLeavesTreeUnchanged() throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve("preview"));
        write(root, "docs/issue.md", "prefix\n" + MARKERS.start()
                + "\n## DOCS-12: Existing\nold content\n" + MARKERS.end() + "\nsuffix\n");
        TreeSnapshot before = TreeSnapshot.capture(root);
        FakeJiraReader jira = reader(new JiraFetchResult.Found(ISSUE));

        SyncOutcome outcome = service(root, jira, "SYNTHETIC-CANARY").run(request(root));

        assertInstanceOf(SyncOutcome.Preview.class, outcome,
                () -> ((SyncOutcome.ValidationFailed) outcome).problems().toString());
        assertTrue(((SyncOutcome.Preview) outcome).report().text().value().contains("+## DOCS-12:"));
        assertEquals(1, jira.callCount());
        assertTrue(before.isUnchangedComparedTo(TreeSnapshot.capture(root)));
    }

    @Test
    void emptyRepositoryIsNoOpWithoutJiraAccessOrFilesystemChanges() throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve("empty"));
        TreeSnapshot before = TreeSnapshot.capture(root);
        FakeJiraReader jira = reader(new JiraFetchResult.Found(ISSUE));

        SyncOutcome outcome = service(root, jira, "SYNTHETIC-CANARY").run(request(root));

        assertEquals(new SyncOutcome.NoOp(NoOpReason.EMPTY_REPOSITORY), outcome);
        assertEquals(0, jira.callCount());
        assertTrue(before.isUnchangedComparedTo(TreeSnapshot.capture(root)));
    }

    @Test
    void repositoryWithoutMarkersIsNoOpWithoutJiraAccess() throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve("unmarked"));
        write(root, "README.md", "Ordinary documentation.\n");
        TreeSnapshot before = TreeSnapshot.capture(root);
        FakeJiraReader jira = reader(new JiraFetchResult.Found(ISSUE));

        SyncOutcome outcome = service(root, jira, "SYNTHETIC-CANARY").run(request(root));

        assertEquals(new SyncOutcome.NoOp(NoOpReason.NO_MARKED_FILES), outcome);
        assertEquals(0, jira.callCount());
        assertTrue(before.isUnchangedComparedTo(TreeSnapshot.capture(root)));
    }

    @Test
    void unchangedPlanIsNoOpAndDoesNotTouchTheTree() throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve("unchanged"));
        String rendered = new SectionRenderer().render(ISSUE, MARKERS);
        write(root, "docs/issue.md", "prefix\n" + MARKERS.start() + "\n"
                + rendered + "\n" + MARKERS.end() + "\nsuffix\n");
        TreeSnapshot before = TreeSnapshot.capture(root);
        FakeJiraReader jira = reader(new JiraFetchResult.Found(ISSUE));

        SyncOutcome outcome = service(root, jira, "SYNTHETIC-CANARY").run(request(root));

        assertEquals(new SyncOutcome.NoOp(NoOpReason.UNCHANGED), outcome);
        assertEquals(1, jira.callCount());
        assertTrue(before.isUnchangedComparedTo(TreeSnapshot.capture(root)));
    }

    @Test
    void ambiguityAndInvalidTargetFailBeforeJiraAccess() throws IOException {
        Path ambiguousRoot = Files.createDirectory(temporaryDirectory.resolve("ambiguous"));
        write(ambiguousRoot, "one.md", marked("old"));
        write(ambiguousRoot, "two.md", marked("old"));
        FakeJiraReader ambiguousJira = reader(new JiraFetchResult.Found(ISSUE));
        SyncOutcome ambiguous = service(ambiguousRoot, ambiguousJira, "SYNTHETIC-CANARY")
                .run(request(ambiguousRoot));

        assertInstanceOf(SyncOutcome.ValidationFailed.class, ambiguous);
        assertEquals(Violation.Code.AMBIGUOUS_TARGET,
                ((SyncOutcome.ValidationFailed) ambiguous).problems().get(0).code());
        assertEquals(0, ambiguousJira.callCount());

        Path targetRoot = Files.createDirectory(temporaryDirectory.resolve("bad-target"));
        write(targetRoot, "present.md", marked("old"));
        FakeJiraReader targetJira = reader(new JiraFetchResult.Found(ISSUE));
        SyncOutcome invalidTarget = service(targetRoot, targetJira, "SYNTHETIC-CANARY")
                .run(new SyncRequest(targetRoot, KEY, Optional.of(docsync.domain.RepoPath.of("missing.md")),
                        MARKERS, false));

        assertInstanceOf(SyncOutcome.ValidationFailed.class, invalidTarget);
        assertEquals(0, targetJira.callCount());
    }

    @Test
    void fetchFailuresLeaveManagedContentUntouchedAndKeep401Separate() throws IOException {
        JiraFetchResult[] results = {
            new JiraFetchResult.NotFound(401),
            new JiraFetchResult.NotFound(403),
            new JiraFetchResult.NotFound(404),
            new JiraFetchResult.TransportFailed(FailureKind.TIMEOUT, 1),
            new JiraFetchResult.TransportFailed(FailureKind.INVALID_RESPONSE, 1)
        };
        int[] expectedCodes = {4, 3, 3, 5, 5};

        for (int index = 0; index < results.length; index++) {
            Path root = Files.createDirectory(temporaryDirectory.resolve("failure-" + index));
            write(root, "docs/issue.md", marked("existing content"));
            TreeSnapshot before = TreeSnapshot.capture(root);
            FakeJiraReader jira = reader(results[index]);

            SyncOutcome outcome = service(root, jira, "SYNTHETIC-CANARY").run(request(root));

            assertEquals(expectedCodes[index], outcome.exitCode());
            assertEquals(1, jira.callCount());
            assertTrue(before.isUnchangedComparedTo(TreeSnapshot.capture(root)));
        }
    }

    @Test
    void redactionValidationFailureDoesNotLeakCanaryOrWrite() throws IOException {
        String canary = TestSecrets.canary();
        JiraIssue secretIssue = new JiraIssue(KEY, "Safe summary", "Open",
                "Description has " + canary, Optional.of("Story"), Optional.empty());
        Path root = Files.createDirectory(temporaryDirectory.resolve("secret"));
        write(root, "docs/issue.md", marked("## DOCS-12: Existing\nexisting content"));
        TreeSnapshot before = TreeSnapshot.capture(root);
        FakeJiraReader jira = reader(new JiraFetchResult.Found(secretIssue));

        SyncOutcome outcome = service(root, jira, canary).run(request(root));

        SyncOutcome.ValidationFailed failed = assertInstanceOf(SyncOutcome.ValidationFailed.class, outcome);
        assertEquals(Violation.Code.SECRET_FOUND, failed.problems().get(0).code());
        assertFalse(failed.problems().toString().contains(canary));
        assertEquals(1, jira.callCount());
        TreeSnapshot after = TreeSnapshot.capture(root);
        assertTrue(before.isUnchangedComparedTo(after),
                () -> before.changedPaths(after).toString());
    }

    @Test
    void applyIsRejectedWithoutRepositoryOrJiraWrites() throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve("apply"));
        write(root, "docs/issue.md", marked("old content"));
        TreeSnapshot before = TreeSnapshot.capture(root);
        FakeJiraReader jira = reader(new JiraFetchResult.Found(ISSUE));

        SyncOutcome outcome = service(root, jira, "SYNTHETIC-CANARY")
                .run(new SyncRequest(root, KEY, Optional.empty(), MARKERS, true));

        assertInstanceOf(SyncOutcome.ValidationFailed.class, outcome);
        assertEquals(0, jira.callCount());
        TreeSnapshot after = TreeSnapshot.capture(root);
        assertTrue(before.isUnchangedComparedTo(after),
                () -> before.changedPaths(after).toString());
    }

    private static SyncService service(Path root, FakeJiraReader jira, String token) {
        return new SyncService(new FileSystemRepository(root), jira, new LayeredRedactor(token));
    }

    private static FakeJiraReader reader(JiraFetchResult result) {
        return new FakeJiraReader(result);
    }

    private static SyncRequest request(Path root) {
        return new SyncRequest(root, KEY, Optional.empty(), MARKERS, false);
    }

    private static String marked(String content) {
        return "prefix\n" + MARKERS.start() + "\n" + content + "\n" + MARKERS.end() + "\nsuffix\n";
    }

    private static void write(Path root, String relative, String content) throws IOException {
        Path path = root.resolve(relative);
        Files.createDirectories(path.getParent());
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }
}
