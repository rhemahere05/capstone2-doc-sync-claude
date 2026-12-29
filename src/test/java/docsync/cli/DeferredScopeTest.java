package docsync.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.adapter.fs.AtomicFileWriter;
import docsync.adapter.fs.FileSystemRepository;
import docsync.adapter.jira.mcp.McpLaunchSpec;
import docsync.application.SyncService;
import docsync.domain.IssueKey;
import docsync.domain.JiraFetchResult;
import docsync.domain.MarkerPair;
import docsync.domain.issue.JiraIssue;
import docsync.domain.redact.LayeredRedactor;
import docsync.testsupport.FakeJiraReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class DeferredScopeTest {

    private static final MarkerPair MARKERS =
            new MarkerPair("<!-- doc-sync:start -->", "<!-- doc-sync:end -->");

    @TempDir
    Path temporaryDirectory;

    @ParameterizedTest
    @MethodSource("deferredFlags")
    void rejectsDeferredFlagsBeforeCreatingTheSyncService(String flag) throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve("flags-" + flag.substring(2)));
        AtomicInteger serviceCreations = new AtomicInteger();

        int exitCode = Main.run(
                new String[] {"--repo", root.toString(), "--issue", "DOCS-12", flag},
                Map.of(), Map.of(),
                arguments -> {
                    serviceCreations.incrementAndGet();
                    throw new AssertionError("Invalid flag reached service creation");
                },
                new AttendedCheck(() -> true));

        assertEquals(2, exitCode);
        assertEquals(0, serviceCreations.get());
    }

    @ParameterizedTest
    @MethodSource("invalidScopeOptions")
    void rejectsMultipleOrPatternedScopesBeforeCreatingTheSyncService(
            String[] scopeOptions) throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve(
                "scope-" + Integer.toUnsignedString(java.util.Arrays.hashCode(scopeOptions))));
        AtomicInteger serviceCreations = new AtomicInteger();
        String[] arguments = new String[4 + scopeOptions.length];
        arguments[0] = "--repo";
        arguments[1] = root.toString();
        arguments[2] = "--issue";
        arguments[3] = "DOCS-12";
        System.arraycopy(scopeOptions, 0, arguments, 4, scopeOptions.length);

        int exitCode = Main.run(arguments, Map.of(), Map.of(), parsed -> {
            serviceCreations.incrementAndGet();
            throw new AssertionError("Invalid scope reached service creation");
        }, new AttendedCheck(() -> true));

        assertEquals(2, exitCode);
        assertEquals(0, serviceCreations.get());
    }

    @Test
    void rejectsDirectoryTargetsBeforeCreatingTheSyncService() throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve("directory-target"));
        Files.createDirectory(root.resolve("docs"));
        AtomicInteger serviceCreations = new AtomicInteger();

        int exitCode = Main.run(
                new String[] {"--repo", root.toString(), "--issue", "DOCS-12",
                        "--target", "docs"},
                Map.of(), Map.of(),
                arguments -> {
                    serviceCreations.incrementAndGet();
                    throw new AssertionError("Directory target reached service creation");
                },
                new AttendedCheck(() -> true));

        assertEquals(2, exitCode);
        assertEquals(0, serviceCreations.get());
    }

    @Test
    void allowsOnlyTheSingleReadOnlyMcpTool() {
        assertEquals("jira_get_issue", McpLaunchSpec.TOOL_NAME);
    }

    @Test
    void blocksApplyWithoutAnInteractiveConsoleBeforeCreatingTheSyncService()
            throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve("unattended-apply"));
        AtomicInteger probes = new AtomicInteger();
        AtomicInteger serviceCreations = new AtomicInteger();

        int exitCode = Main.run(
                new String[] {"--repo", root.toString(), "--issue", "DOCS-12",
                        "--target", "doc.md", "--apply"},
                Map.of(), Map.of(),
                arguments -> {
                    serviceCreations.incrementAndGet();
                    throw new AssertionError("Unattended apply reached service creation");
                },
                new AttendedCheck(() -> {
                    probes.incrementAndGet();
                    return false;
                }));

        assertEquals(2, exitCode);
        assertEquals(1, probes.get());
        assertEquals(0, serviceCreations.get());
    }

    @Test
    void allowsPreviewWithoutAnInteractiveConsole() throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve("unattended-preview"));
        FakeJiraReader jira = reader();
        AtomicInteger probes = new AtomicInteger();

        int exitCode = Main.run(
                new String[] {"--repo", root.toString(), "--issue", "DOCS-12"},
                Map.of(), Map.of(),
                arguments -> new SyncService(
                        new FileSystemRepository(root), jira, new LayeredRedactor()),
                new AttendedCheck(() -> {
                    probes.incrementAndGet();
                    return false;
                }));

        assertEquals(0, exitCode);
        assertEquals(0, probes.get());
        assertEquals(0, jira.callCount());
    }

    @Test
    void permitsApplyWhenTheInjectedConsoleProbeIsInteractive() throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve("attended-apply"));
        Path document = root.resolve("doc.md");
        Files.writeString(document,
                "before\n" + MARKERS.start() + "\n"
                        + "## DOCS-12: Previous\nold\n"
                        + MARKERS.end() + "\nafter\n");
        FakeJiraReader jira = reader();

        int exitCode = Main.run(
                new String[] {"--repo", root.toString(), "--issue", "DOCS-12",
                        "--target", "doc.md", "--apply"},
                Map.of(), Map.of(),
                arguments -> new SyncService(
                        new FileSystemRepository(root), jira, new LayeredRedactor(),
                        new AtomicFileWriter(root)),
                new AttendedCheck(() -> true));

        assertEquals(0, exitCode);
        assertEquals(1, jira.callCount());
        assertTrue(Files.readString(document).contains("Synthetic summary"));
    }

    private static Stream<String> deferredFlags() {
        return Stream.of("--publish", "--commit", "--push", "--merge",
                "--create-pr", "--sync-all", "--tag", "--release");
    }

    private static Stream<Arguments> invalidScopeOptions() {
        return Stream.of(
                Arguments.of((Object) new String[] {"--issue", "DOCS-13"}),
                Arguments.of((Object) new String[] {"--issue", "DOCS-12,DOCS-13"}),
                Arguments.of((Object) new String[] {
                        "--target", "one.md", "--target", "two.md"
                }),
                Arguments.of((Object) new String[] {"--target", "one.md,two.md"}),
                Arguments.of((Object) new String[] {"--target", "docs/*.md"}),
                Arguments.of((Object) new String[] {"--target", "docs/[ab].md"}));
    }

    private static FakeJiraReader reader() {
        return new FakeJiraReader(new JiraFetchResult.Found(new JiraIssue(
                IssueKey.of("DOCS-12"), "Synthetic summary", "Open", "Synthetic description",
                Optional.of("Story"), Optional.empty())));
    }
}
