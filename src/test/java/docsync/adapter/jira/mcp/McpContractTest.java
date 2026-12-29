package docsync.adapter.jira.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.domain.IssueKey;
import docsync.domain.JiraFetchResult;
import docsync.domain.Violation;
import docsync.domain.issue.JiraIssue;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import docsync.testsupport.TestSecrets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class McpContractTest {

    private static final String CANARY = TestSecrets.canary();
    private static final Set<String> CHILD_ENVIRONMENT_NAMES =
            McpLaunchSpec.childEnvironment("https://jira.invalid", CANARY, System.getenv()).keySet();

    @TempDir
    Path temporaryDirectory;

    @Test
    void stdioServerGetsRestrictedEnvironmentAndOneReadOnlyIssueCall() throws IOException {
        McpLaunchSpec spec = launchSpec("found");
        McpJiraReader reader = reader(spec);

        JiraFetchResult result = reader.fetch(IssueKey.of("DOCS-12"));

        JiraIssue issue = assertInstanceOf(JiraFetchResult.Found.class, result,
                () -> result.toString()).issue();
        assertEquals("DOCS-12", issue.key().value());
        assertEquals("Synthetic summary", issue.summary());
        assertEquals("Open", issue.status());
        assertEquals("Synthetic description", issue.description());
        assertEquals(java.util.Optional.empty(), issue.acceptanceCriteria());
        assertEquals(CANARY, spec.environment().get("JIRA_PERSONAL_TOKEN"));
        assertEquals(CHILD_ENVIRONMENT_NAMES, spec.environment().keySet());
        assertFalse(spec.arguments().toString().contains(CANARY));
        assertTrue(spec.arguments().contains("--read-only"));
    }

    @Test
    void mapsAuthenticationAndPermissionErrorsWithoutRetryOrWrites() throws IOException {
        JiraFetchResult unauthorized = reader(launchSpec("401"))
                .fetch(IssueKey.of("DOCS-12"));
        JiraFetchResult forbidden = reader(launchSpec("403"))
                .fetch(IssueKey.of("DOCS-12"));
        JiraFetchResult missing = reader(launchSpec("404"))
                .fetch(IssueKey.of("DOCS-12"));
        JiraFetchResult unknown = reader(launchSpec("500"))
                .fetch(IssueKey.of("DOCS-12"));

        assertInstanceOf(JiraFetchResult.AuthFailed.class, unauthorized);
        assertEquals(new JiraFetchResult.NotFound(403), forbidden);
        assertEquals(new JiraFetchResult.NotFound(404), missing);
        assertInstanceOf(JiraFetchResult.TransportFailed.class, unknown);
    }

    @Test
    void rejectsWrongServerVersionAndUnapprovedToolsBeforeCallingAnything() throws IOException {
        JiraFetchResult wrongVersion = reader(launchSpec("wrong-version"))
                .fetch(IssueKey.of("DOCS-12"));
        JiraFetchResult invalidArguments = reader(launchSpec("invalid-arguments"))
                .fetch(IssueKey.of("DOCS-12"));

        assertEquals(new JiraFetchResult.ConfigurationFailed(Violation.Code.INVALID_ARGUMENT),
                wrongVersion);
        assertInstanceOf(JiraFetchResult.TransportFailed.class, invalidArguments);
    }

    @Test
    void mapperTreatsNullCustomFieldValueAsEmptyAndRejectsMismatchedKey() {
        Map<String, Object> response = McpStdioStub.syntheticIssue();
        JiraIssue issue = new McpIssueMapper().map(IssueKey.of("DOCS-12"), response);

        assertTrue(issue.acceptanceCriteria().isEmpty());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new McpIssueMapper().map(IssueKey.of("DOCS-13"), response));
    }

    @Test
    void lockAndEmptyEnvironmentFilesAreRequiredAndValidated() throws IOException {
        McpLaunchSpec valid = launchSpec("found");
        assertEquals(0, Files.size(valid.emptyEnvFile()));
        assertTrue(Files.readString(valid.requirementsLock()).contains("mcp-atlassian==0.25.2"));

        Path nonEmpty = Files.writeString(
                temporaryDirectory.resolve("not-empty.env"), "JIRA_PERSONAL_TOKEN=wrong");
        McpLaunchSpec invalid = new McpLaunchSpec(
                valid.executable(), valid.arguments(), valid.environment(), valid.workingDirectory(),
                nonEmpty, valid.requirementsLock(), valid.expectedServerVersion(),
                valid.maximumMessageBytes(), Duration.ofSeconds(120));

        JiraFetchResult result = reader(invalid).fetch(IssueKey.of("DOCS-12"));
        assertEquals(new JiraFetchResult.ConfigurationFailed(Violation.Code.INVALID_ARGUMENT), result);
    }

    private McpJiraReader reader(McpLaunchSpec spec) {
        return new McpJiraReader(
                Map.of("JIRA_URL", "https://jira.invalid", "JIRA_PAT", CANARY),
                ignored -> true,
                (url, token) -> spec);
    }

    private McpLaunchSpec launchSpec(String mode) throws IOException {
        Path work = Files.createDirectory(temporaryDirectory.resolve("work-" + mode));
        Path emptyEnv = Files.createFile(temporaryDirectory.resolve("empty-" + mode + ".env"));
        Path lock = Files.writeString(temporaryDirectory.resolve("lock-" + mode + ".txt"),
                "mcp-atlassian==0.25.2\n    --hash=sha256:"
                        + "0123456789abcdef".repeat(4));
        Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe")
                .toAbsolutePath().normalize();
        if (!Files.isRegularFile(java)) {
            java = Path.of(System.getProperty("java.home"), "bin", "java")
                    .toAbsolutePath().normalize();
        }
        List<String> args = List.of(
                "-cp", System.getProperty("java.class.path"),
                McpStdioStub.class.getName(),
                mode,
                "--read-only", "--env-file", emptyEnv.toString(), "mcp-atlassian");
        return new McpLaunchSpec(java, args, childEnvironment(), work, emptyEnv, lock,
                McpLaunchSpec.SERVER_VERSION, McpLaunchSpec.MAXIMUM_MESSAGE_BYTES,
                Duration.ofSeconds(4));
    }

    private static Map<String, String> childEnvironment() {
        return McpLaunchSpec.childEnvironment("https://jira.invalid", CANARY, System.getenv());
    }
}
