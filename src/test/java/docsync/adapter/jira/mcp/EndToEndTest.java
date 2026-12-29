package docsync.adapter.jira.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import docsync.adapter.console.ConsoleReporter;
import docsync.adapter.fs.AtomicFileWriter;
import docsync.adapter.fs.FileSystemRepository;
import docsync.adapter.jira.rest.RestAdapterTestSupport;
import docsync.adapter.jira.rest.RestJiraReader;
import docsync.application.SyncService;
import docsync.domain.IssueKey;
import docsync.domain.JiraFetchResult;
import docsync.domain.MarkerPair;
import docsync.domain.NoOpReason;
import docsync.domain.RepoPath;
import docsync.domain.SyncOutcome;
import docsync.domain.SyncRequest;
import docsync.domain.issue.JiraIssue;
import docsync.domain.redact.LayeredRedactor;
import docsync.domain.render.SectionRenderer;
import docsync.port.DocumentWritePort;
import docsync.port.JiraReadPort;
import docsync.testsupport.TestSecrets;
import docsync.testsupport.TreeSnapshot;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EndToEndTest {

    private static final String CANARY = TestSecrets.canary();
    private static final IssueKey KEY = IssueKey.of("DOCS-12");
    private static final MarkerPair MARKERS =
            new MarkerPair("<!-- doc-sync:start -->", "<!-- doc-sync:end -->");
    private static final JiraIssue ISSUE = new JiraIssue(
            KEY,
            "Synthetic summary",
            "Open",
            "Synthetic description",
            Optional.of("Story"),
            Optional.empty());
    @TempDir
    Path temporaryDirectory;

    @Test
    void bothAdaptersPreviewWithoutChangingTheTreeOrLeakingCanaryForms() throws IOException {
        for (String adapter : List.of("rest", "mcp")) {
            Path root = repository("preview-" + adapter, "old content");
            Files.writeString(root.resolve(".env"), "JIRA_PERSONAL_TOKEN=synthetic-decoy");
            TreeSnapshot before = TreeSnapshot.capture(root);

            SyncOutcome outcome;
            List<String> restMethods = List.of();
            if ("rest".equals(adapter)) {
                try (RestStub stub = restStub(200, 200, false)) {
                    outcome = run(root, restReader(stub), false, null);
                    restMethods = List.copyOf(stub.methods());
                }
            } else {
                outcome = run(root, mcpReader("found"), false, null);
            }

            assertInstanceOf(SyncOutcome.Preview.class, outcome);
            assertTrue(before.isUnchangedComparedTo(TreeSnapshot.capture(root)));
            if ("rest".equals(adapter)) {
                assertTrue(restMethods.stream().allMatch(method -> method.startsWith("GET ")));
                assertEquals(2, restMethods.size());
            }
            assertNoCanaryForms(render(outcome), root);
        }
    }

    @Test
    void bothAdaptersApplyOnlyOnRequestAndSecondApplyIsAByteExactNoOp() throws IOException {
        for (String adapter : List.of("rest", "mcp")) {
            Path root = repository("apply-" + adapter, "old content");
            SyncOutcome first;
            if ("rest".equals(adapter)) {
                try (RestStub stub = restStub(200, 200, false)) {
                    first = run(root, restReader(stub), true,
                            new AtomicFileWriter(root));
                }
            } else {
                first = run(root, mcpReader("found"), true, new AtomicFileWriter(root));
            }

            assertInstanceOf(SyncOutcome.Applied.class, first);
            String written = Files.readString(root.resolve("doc.md"));
            assertTrue(written.contains("Synthetic summary"));
            TreeSnapshot afterApply = TreeSnapshot.capture(root);

            SyncOutcome second;
            if ("rest".equals(adapter)) {
                try (RestStub stub = restStub(200, 200, false)) {
                    second = run(root, restReader(stub), true,
                            new AtomicFileWriter(root));
                }
            } else {
                second = run(root, mcpReader("found"), true, new AtomicFileWriter(root));
            }

            assertEquals(new SyncOutcome.NoOp(NoOpReason.UNCHANGED), second);
            assertTrue(afterApply.isUnchangedComparedTo(TreeSnapshot.capture(root)));
        }
    }

    @Test
    void bothAdaptersPreserveTreesForFetchAndValidationFailures() throws IOException {
        Map<String, Integer> statusCases = Map.of("401", 4, "403", 3, "404", 3, "500", 5);
        for (String adapter : List.of("rest", "mcp")) {
            for (Map.Entry<String, Integer> scenario : statusCases.entrySet()) {
                Path root = repository(adapter + "-" + scenario.getKey(), "existing section");
                TreeSnapshot before = TreeSnapshot.capture(root);
                SyncOutcome outcome;
                if ("rest".equals(adapter)) {
                    int issueStatus = Integer.parseInt(scenario.getKey());
                    try (RestStub stub = restStub(200, issueStatus, false)) {
                        outcome = run(root, restReader(stub), true, new AtomicFileWriter(root));
                    }
                } else {
                    outcome = run(root, mcpReader(scenario.getKey()), true,
                            new AtomicFileWriter(root));
                }
                assertEquals(scenario.getValue(), outcome.exitCode(), scenario.getKey());
                assertNoCanaryForms(render(outcome), root);
                assertTrue(before.isUnchangedComparedTo(TreeSnapshot.capture(root)));
            }

            Path malformedRoot = repository(adapter + "-malformed", "existing section");
            TreeSnapshot malformedBefore = TreeSnapshot.capture(malformedRoot);
            SyncOutcome malformed;
            if ("rest".equals(adapter)) {
                try (RestStub stub = restStub(200, 200, true)) {
                    malformed = run(malformedRoot, restReader(stub), true,
                            new AtomicFileWriter(malformedRoot));
                }
            } else {
                malformed = run(malformedRoot, mcpReader("malformed"), true,
                        new AtomicFileWriter(malformedRoot));
            }
            assertEquals(5, malformed.exitCode());
            assertNoCanaryForms(render(malformed), malformedRoot);
            assertTrue(malformedBefore.isUnchangedComparedTo(TreeSnapshot.capture(malformedRoot)));

            Path secretRoot = repository(adapter + "-secret", "existing section");
            TreeSnapshot secretBefore = TreeSnapshot.capture(secretRoot);
            SyncOutcome secret;
            if ("rest".equals(adapter)) {
                try (RestStub stub = restStub(200, 200, false, CANARY)) {
                    secret = run(secretRoot, restReader(stub), true,
                            new AtomicFileWriter(secretRoot));
                }
            } else {
                secret = run(secretRoot, mcpReader("secret"), true,
                        new AtomicFileWriter(secretRoot));
            }
            assertEquals(2, secret.exitCode());
            assertFalse(render(secret).contains(CANARY));
            assertTrue(secretBefore.isUnchangedComparedTo(TreeSnapshot.capture(secretRoot)));
            assertNoCanaryForms(render(secret), secretRoot);
        }
    }

    @Test
    void bothAdaptersReportUnchangedAndWriteFailureWithoutTouchingTheDocument() throws IOException {
        for (String adapter : List.of("rest", "mcp")) {
            Path unchangedRoot = Files.createDirectory(
                    temporaryDirectory.resolve(adapter + "-unchanged"));
            Files.writeString(unchangedRoot.resolve("doc.md"),
                    "before\n" + MARKERS.start() + "\n"
                            + new SectionRenderer().render(ISSUE, MARKERS) + "\n"
                            + MARKERS.end() + "\nafter\n");
            TreeSnapshot unchangedBefore = TreeSnapshot.capture(unchangedRoot);
            SyncOutcome unchanged;
            if ("rest".equals(adapter)) {
                try (RestStub stub = restStub(200, 200, false)) {
                    unchanged = run(unchangedRoot, restReader(stub), false, null);
                }
            } else {
                unchanged = run(unchangedRoot, mcpReader("found"), false, null);
            }
            assertEquals(new SyncOutcome.NoOp(NoOpReason.UNCHANGED), unchanged);
            assertTrue(unchangedBefore.isUnchangedComparedTo(TreeSnapshot.capture(unchangedRoot)));

            Path failedWriteRoot = repository(adapter + "-write-failed", "old content");
            TreeSnapshot beforeWriteFailure = TreeSnapshot.capture(failedWriteRoot);
            DocumentWritePort failingWriter = (path, expected, bytes) -> {
                throw new IOException("synthetic write failure");
            };
            SyncOutcome writeFailed;
            if ("rest".equals(adapter)) {
                try (RestStub stub = restStub(200, 200, false)) {
                    writeFailed = run(failedWriteRoot, restReader(stub), true,
                            failingWriter);
                }
            } else {
                writeFailed = run(failedWriteRoot, mcpReader("found"), true, failingWriter);
            }
            assertInstanceOf(SyncOutcome.WriteFailed.class, writeFailed);
            assertTrue(beforeWriteFailure.isUnchangedComparedTo(
                    TreeSnapshot.capture(failedWriteRoot)));
        }
    }

    private SyncOutcome run(
            Path root, JiraReadPort reader, boolean apply, DocumentWritePort writer) {
        try (SyncService service = new SyncService(
                new FileSystemRepository(root), reader, new LayeredRedactor(CANARY), writer)) {
            return service.run(new SyncRequest(
                    root, KEY, Optional.of(RepoPath.of("doc.md")), MARKERS, apply));
        }
    }

    private Path repository(String name, String content) throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve(name));
        Files.writeString(root.resolve("doc.md"),
                "before\n" + MARKERS.start() + "\n"
                        + "## DOCS-12: Previous\n" + content + "\n"
                        + MARKERS.end() + "\nafter\n");
        return root;
    }

    private McpJiraReader mcpReader(String mode) throws IOException {
        Path work = Files.createDirectory(temporaryDirectory.resolve("work-" + mode
                + "-" + System.nanoTime()));
        Path emptyEnv = Files.createFile(temporaryDirectory.resolve("empty-" + mode
                + "-" + System.nanoTime() + ".env"));
        Path lock = Files.writeString(temporaryDirectory.resolve("lock-" + mode
                + "-" + System.nanoTime() + ".txt"),
                "mcp-atlassian==0.25.2\n    --hash=sha256:"
                        + "0123456789abcdef".repeat(4));
        Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe")
                .toAbsolutePath().normalize();
        if (!Files.isRegularFile(java)) {
            java = Path.of(System.getProperty("java.home"), "bin", "java")
                    .toAbsolutePath().normalize();
        }
        List<String> arguments = List.of(
                "-cp", System.getProperty("java.class.path"),
                McpStdioStub.class.getName(),
                mode,
                "--read-only", "--env-file", emptyEnv.toString(), "mcp-atlassian");
        Map<String, String> childEnvironment =
                McpLaunchSpec.childEnvironment("https://jira.invalid", CANARY, System.getenv());
        McpLaunchSpec spec = new McpLaunchSpec(
                java, arguments, childEnvironment, work, emptyEnv, lock,
                McpLaunchSpec.SERVER_VERSION, McpLaunchSpec.MAXIMUM_MESSAGE_BYTES,
                Duration.ofSeconds(4));
        return new McpJiraReader(
                Map.of("JIRA_URL", "https://jira.invalid", "JIRA_PAT", CANARY),
                ignored -> true,
                (url, token) -> spec);
    }

    private RestJiraReader restReader(RestStub stub) {
        return RestAdapterTestSupport.reader(
                Map.of("JIRA_PAT", CANARY), stub.baseUri());
    }

    private RestStub restStub(int myselfStatus, int issueStatus, boolean malformed)
            throws IOException {
        return restStub(myselfStatus, issueStatus, malformed, "Synthetic summary");
    }

    private RestStub restStub(
            int myselfStatus, int issueStatus, boolean malformed, String summary) throws IOException {
        RestStub stub = new RestStub(myselfStatus, issueStatus, malformed, summary);
        stub.start();
        return stub;
    }

    private String render(SyncOutcome outcome) throws IOException {
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try (PrintStream stream = new PrintStream(captured, true, StandardCharsets.UTF_8)) {
            System.setOut(stream);
            System.setErr(stream);
            new ConsoleReporter().report(outcome);
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
        return captured.toString(StandardCharsets.UTF_8);
    }

    private void assertNoCanaryForms(String output, Path root) throws IOException {
        String base64 = Base64.getEncoder().encodeToString(CANARY.getBytes(StandardCharsets.UTF_8));
        String percentEncoded = percentEncode(CANARY);
        assertFalse(output.contains(CANARY));
        assertFalse(output.contains(base64));
        assertFalse(output.contains(percentEncoded));
        try (var files = Files.walk(root)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                String contents = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                assertFalse(contents.contains(CANARY));
                assertFalse(contents.contains(base64));
                assertFalse(contents.contains(percentEncoded));
            }
        }
        Path buildOutput = Path.of("target");
        if (Files.isDirectory(buildOutput)) {
            try (var files = Files.walk(buildOutput)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String contents = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                    assertFalse(contents.contains(CANARY), file.toString());
                    assertFalse(contents.contains(base64), file.toString());
                    assertFalse(contents.contains(percentEncoded), file.toString());
                }
            }
        }
    }

    private static String percentEncode(String value) {
        StringBuilder encoded = new StringBuilder();
        for (byte item : value.getBytes(StandardCharsets.UTF_8)) {
            encoded.append('%').append(String.format("%02X", item & 0xFF));
        }
        return encoded.toString();
    }

    private static String issueResponse(String summary) {
        return "{\"key\":\"DOCS-12\",\"fields\":{\"summary\":\"" + summary
                + "\",\"status\":{\"name\":\"Open\"},"
                + "\"description\":\"Synthetic description\","
                + "\"issuetype\":{\"name\":\"Story\"},"
                + "\"customfield_12700\":{\"value\":null}}}";
    }

    private static final class RestStub implements AutoCloseable {

        private final int myselfStatus;
        private final int issueStatus;
        private final boolean malformed;
        private final String summary;
        private final List<String> methods = new ArrayList<>();
        private HttpServer server;

        private RestStub(int myselfStatus, int issueStatus, boolean malformed, String summary) {
            this.myselfStatus = myselfStatus;
            this.issueStatus = issueStatus;
            this.malformed = malformed;
            this.summary = summary;
        }

        private void start() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", this::handle);
            server.start();
        }

        private URI baseUri() {
            return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        }

        private List<String> methods() {
            return methods;
        }

        @Override
        public void close() {
            server.stop(0);
        }

        private void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getRawPath();
            methods.add(exchange.getRequestMethod() + " " + path);
            int status;
            String body;
            if (path.endsWith("/myself")) {
                status = myselfStatus;
                body = "{}";
            } else {
                status = issueStatus;
                body = malformed ? "{invalid-json" : issueResponse(summary);
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        }
    }
}
