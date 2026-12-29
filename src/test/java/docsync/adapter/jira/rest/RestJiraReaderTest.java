package docsync.adapter.jira.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import docsync.domain.FailureKind;
import docsync.domain.IssueKey;
import docsync.domain.JiraFetchResult;
import docsync.domain.issue.JiraIssue;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import docsync.testsupport.TestSecrets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RestJiraReaderTest {

    private static final String TOKEN = TestSecrets.canary();
    private static final String ISSUE_JSON = """
            {"key":"DOCS-12","fields":{"summary":"Synthetic summary",
            "status":{"name":"Open"},"description":"Synthetic description",
            "issuetype":{"name":"Story"},"customfield_12700":{"value":"Criterion"}}}
            """;

    private HttpServer server;
    private URI baseUri;
    private final List<String> requests = new ArrayList<>();
    private final List<String> authorization = new ArrayList<>();
    private final AtomicInteger myselfCalls = new AtomicInteger();
    private int myselfStatus = 200;
    private int issueStatus = 200;
    private int failFirstMyselfRequests;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        baseUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void performsOnlyAuthenticatedGetsToPreflightAndExactIssueFields() {
        JiraFetchResult result = reader(Duration.ofSeconds(2), Duration.ofSeconds(5))
                .fetch(IssueKey.of("DOCS-12"));

        JiraIssue issue = assertInstanceOf(JiraFetchResult.Found.class, result).issue();
        assertEquals("Criterion", issue.acceptanceCriteria().orElseThrow());
        assertEquals(List.of(
                "GET /rest/api/2/myself",
                "GET /rest/api/2/issue/DOCS-12?fields=summary,status,description,issuetype,customfield_12700"),
                requests);
        assertEquals(List.of("Bearer " + TOKEN, "Bearer " + TOKEN), authorization);
    }

    @Test
    void mapsUnauthorizedAndForbiddenResponsesAndNeverFollowsRedirects() {
        myselfStatus = 401;
        JiraFetchResult unauthorized = reader(Duration.ofSeconds(2), Duration.ofSeconds(5))
                .fetch(IssueKey.of("DOCS-12"));
        assertInstanceOf(JiraFetchResult.AuthFailed.class, unauthorized);
        assertEquals(1, requests.size());

        requests.clear();
        authorization.clear();
        myselfCalls.set(0);
        myselfStatus = 403;
        assertEquals(new JiraFetchResult.NotFound(403),
                reader(Duration.ofSeconds(2), Duration.ofSeconds(5))
                        .fetch(IssueKey.of("DOCS-12")));

        requests.clear();
        authorization.clear();
        myselfCalls.set(0);
        myselfStatus = 302;
        JiraFetchResult redirect = reader(Duration.ofSeconds(2), Duration.ofSeconds(5))
                .fetch(IssueKey.of("DOCS-12"));
        assertEquals(new JiraFetchResult.TransportFailed(FailureKind.INVALID_RESPONSE, 1), redirect);
        assertEquals(1, requests.size());
    }

    @Test
    void retriesTransientStatusButDoesNotRetryAuthenticationFailures() {
        failFirstMyselfRequests = 1;
        JiraFetchResult retried = reader(Duration.ofSeconds(2), Duration.ofSeconds(5))
                .fetch(IssueKey.of("DOCS-12"));
        assertInstanceOf(JiraFetchResult.Found.class, retried);
        assertEquals(3, requests.size());
        assertEquals(2, myselfCalls.get());

        requests.clear();
        authorization.clear();
        myselfCalls.set(0);
        failFirstMyselfRequests = 0;
        myselfStatus = 401;
        reader(Duration.ofSeconds(2), Duration.ofSeconds(5)).fetch(IssueKey.of("DOCS-12"));
        assertEquals(1, requests.size());
    }

    @Test
    void rejectsMalformedJsonAndMismatchedIssueKeys() {
        myselfStatus = 200;
        issueStatus = 200;
        server.removeContext("/");
        server.createContext("/", exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/myself")) {
                respond(exchange, 200, "{}");
            } else {
                respond(exchange, 200, "{\"key\":\"DOCS-13\",\"fields\":{}}");
            }
        });

        JiraFetchResult result = reader(Duration.ofSeconds(2), Duration.ofSeconds(5))
                .fetch(IssueKey.of("DOCS-12"));

        assertEquals(new JiraFetchResult.TransportFailed(FailureKind.INVALID_RESPONSE, 1), result);
    }

    private RestJiraReader reader(Duration requestTimeout, Duration fetchTimeout) {
        RetryPolicy policy = new RetryPolicy(
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
                ignored -> { },
                () -> 0.5);
        return new RestJiraReader(
                Map.of("JIRA_URL", baseUri.toString(), "JIRA_PAT", TOKEN),
                HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build(),
                ignored -> true, policy, requestTimeout, fetchTimeout, System::nanoTime);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getRawPath();
        requests.add(exchange.getRequestMethod() + " " + path
                + (exchange.getRequestURI().getRawQuery() == null
                        ? "" : "?" + exchange.getRequestURI().getRawQuery()));
        authorization.add(exchange.getRequestHeaders().getFirst("Authorization"));
        if ("/rest/api/2/myself".equals(path)) {
            int call = myselfCalls.incrementAndGet();
            int status = call <= failFirstMyselfRequests ? 503 : myselfStatus;
            respond(exchange, status, "{}");
        } else {
            respond(exchange, issueStatus, ISSUE_JSON);
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (status == 302) {
            exchange.getResponseHeaders().set("Location", "https://example.invalid/login");
        }
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
