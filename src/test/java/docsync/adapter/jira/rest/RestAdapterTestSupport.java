package docsync.adapter.jira.rest;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

public final class RestAdapterTestSupport {

    private RestAdapterTestSupport() {
    }

    public static RestJiraReader reader(Map<String, String> environment, URI baseUri) {
        RetryPolicy policy = new RetryPolicy(
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
                ignored -> { },
                () -> 0.5);
        Map<String, String> readerEnvironment = new HashMap<>(environment);
        readerEnvironment.put("JIRA_URL", baseUri.toString());
        return new RestJiraReader(
                readerEnvironment,
                HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build(),
                ignored -> true,
                policy,
                Duration.ofSeconds(2),
                Duration.ofSeconds(6),
                System::nanoTime);
    }
}
