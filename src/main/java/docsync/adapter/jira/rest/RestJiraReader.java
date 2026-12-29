package docsync.adapter.jira.rest;

import docsync.domain.FailureKind;
import docsync.domain.IssueKey;
import docsync.domain.JiraFetchResult;
import docsync.domain.Violation;
import docsync.domain.security.EndpointPolicy;
import docsync.domain.security.OriginPolicy;
import docsync.port.JiraReadPort;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

public final class RestJiraReader implements JiraReadPort {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration FETCH_TIMEOUT = Duration.ofSeconds(90);

    private final String jiraUrl;
    private final String token;
    private final HttpClient client;
    private final Predicate<URI> originAllowed;
    private final RetryPolicy retryPolicy;
    private final Duration requestTimeout;
    private final Duration fetchTimeout;
    private final LongSupplier ticker;
    private final RestIssueMapper issueMapper;

    public RestJiraReader(Map<String, String> environment) {
        this(environment, newHttpClient(), defaultOriginPredicate(), new RetryPolicy(),
                REQUEST_TIMEOUT, FETCH_TIMEOUT, System::nanoTime);
    }

    RestJiraReader(
            Map<String, String> environment,
            HttpClient client,
            Predicate<URI> originAllowed,
            RetryPolicy retryPolicy,
            Duration requestTimeout,
            Duration fetchTimeout,
            LongSupplier ticker) {
        Objects.requireNonNull(environment, "environment");
        this.jiraUrl = environment.get("JIRA_URL");
        this.token = environment.get("JIRA_PAT");
        this.client = Objects.requireNonNull(client, "client");
        if (client.followRedirects() != HttpClient.Redirect.NEVER) {
            throw new IllegalArgumentException("Jira HTTP client must not follow redirects");
        }
        this.originAllowed = Objects.requireNonNull(originAllowed, "originAllowed");
        this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy");
        this.requestTimeout = requirePositive(requestTimeout, "requestTimeout");
        this.fetchTimeout = requirePositive(fetchTimeout, "fetchTimeout");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.issueMapper = new RestIssueMapper();
    }

    @Override
    public JiraFetchResult fetch(IssueKey key) {
        Objects.requireNonNull(key, "key");
        URI baseUri;
        try {
            baseUri = parseBaseUri(jiraUrl);
        } catch (IllegalArgumentException exception) {
            return new JiraFetchResult.ConfigurationFailed(Violation.Code.INVALID_ORIGIN);
        }
        if (!originAllowed.test(baseUri)) {
            return new JiraFetchResult.ConfigurationFailed(Violation.Code.INVALID_ORIGIN);
        }
        if (token == null || token.isBlank()) {
            return new JiraFetchResult.AuthFailed();
        }

        Deadline deadline = Deadline.after(fetchTimeout, ticker);
        URI myself = baseUri.resolve("/rest/api/2/myself");
        RequestResult preflight = request(myself, deadline);
        if (preflight.failure().isPresent()) {
            return preflight.failure().get();
        }
        HttpResponse<byte[]> preflightResponse = preflight.response().orElseThrow();
        if (isLoginFailure(preflightResponse)) {
            return new JiraFetchResult.AuthFailed();
        }
        JiraFetchResult statusFailure = mapStatus(preflightResponse.statusCode());
        if (statusFailure != null) {
            return statusFailure;
        }
        if (!isSuccess(preflightResponse.statusCode())) {
            return invalidResponse();
        }

        URI issueUri = baseUri.resolve("/rest/api/2/issue/" + key.value()
                + "?fields=" + RestIssueMapper.requestedFields());
        if (!EndpointPolicy.allows("GET", issueUri)) {
            return new JiraFetchResult.ConfigurationFailed(Violation.Code.INVALID_ENDPOINT);
        }
        RequestResult issueResult = request(issueUri, deadline);
        if (issueResult.failure().isPresent()) {
            return issueResult.failure().get();
        }
        HttpResponse<byte[]> issueResponse = issueResult.response().orElseThrow();
        if (isLoginFailure(issueResponse)) {
            return new JiraFetchResult.AuthFailed();
        }
        JiraFetchResult issueStatusFailure = mapStatus(issueResponse.statusCode());
        if (issueStatusFailure != null) {
            return issueStatusFailure;
        }
        if (!isSuccess(issueResponse.statusCode())) {
            return invalidResponse();
        }
        try {
            return new JiraFetchResult.Found(issueMapper.map(key, issueResponse.body()));
        } catch (IllegalArgumentException exception) {
            return invalidResponse();
        }
    }

    @Override
    public void close() {
    }

    private RequestResult request(URI endpoint, Deadline deadline) {
        if (!EndpointPolicy.allows("GET", endpoint)) {
            return RequestResult.failure(
                    new JiraFetchResult.ConfigurationFailed(Violation.Code.INVALID_ENDPOINT));
        }
        for (int attempt = 1; attempt <= RetryPolicy.MAX_ATTEMPTS; attempt++) {
            long remainingNanos = deadline.remainingNanos();
            if (remainingNanos <= 0) {
                return RequestResult.failure(new JiraFetchResult.TransportFailed(
                        FailureKind.TIMEOUT, attempt));
            }
            Duration timeout = Duration.ofNanos(Math.min(requestTimeout.toNanos(), remainingNanos));
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(timeout)
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .GET()
                    .build();
            CompletableFuture<HttpResponse<byte[]>> responseFuture =
                    client.sendAsync(request, ignored -> new CappedBodySubscriber());
            try {
                HttpResponse<byte[]> response =
                        responseFuture.get(deadline.remainingNanos(), TimeUnit.NANOSECONDS);
                if (retryPolicy.isRetryableStatus(response.statusCode())) {
                    if (retryPolicy.waitBeforeRetry(attempt,
                            response.headers().firstValue("Retry-After"), deadline)) {
                        continue;
                    }
                    return RequestResult.failure(new JiraFetchResult.TransportFailed(
                            response.statusCode() == 429
                                    ? FailureKind.RATE_LIMITED : FailureKind.SERVER_ERROR,
                            attempt));
                }
                return RequestResult.response(response);
            } catch (TimeoutException exception) {
                responseFuture.cancel(true);
                if (retryPolicy.isRetryableFailure(exception)
                        && retry(attempt, Optional.empty(), deadline)) {
                    continue;
                }
                return RequestResult.failure(new JiraFetchResult.TransportFailed(
                        FailureKind.TIMEOUT, attempt));
            } catch (ExecutionException exception) {
                Throwable cause = unwrap(exception);
                if (isBodyTooLarge(cause)) {
                    return RequestResult.failure(new JiraFetchResult.TransportFailed(
                            FailureKind.RESPONSE_TOO_LARGE, attempt));
                }
                if (retryPolicy.isRetryableFailure(cause)
                        && retry(attempt, Optional.empty(), deadline)) {
                    continue;
                }
                return RequestResult.failure(new JiraFetchResult.TransportFailed(
                        failureKind(cause), attempt));
            } catch (InterruptedException exception) {
                responseFuture.cancel(true);
                Thread.currentThread().interrupt();
                return RequestResult.failure(new JiraFetchResult.TransportFailed(
                        FailureKind.OTHER, attempt));
            } catch (IllegalArgumentException | IllegalStateException | SecurityException exception) {
                responseFuture.cancel(true);
                return RequestResult.failure(new JiraFetchResult.TransportFailed(
                        FailureKind.OTHER, attempt));
            }
        }
        return RequestResult.failure(new JiraFetchResult.TransportFailed(
                FailureKind.OTHER, RetryPolicy.MAX_ATTEMPTS));
    }

    private boolean retry(int attempt, Optional<String> retryAfter, Deadline deadline) {
        try {
            return retryPolicy.waitBeforeRetry(attempt, retryAfter, deadline);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static URI parseBaseUri(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Jira URL is missing");
        }
        URI uri = URI.create(value);
        String path = uri.getRawPath();
        if (uri.getScheme() == null || uri.getHost() == null
                || (path != null && !path.isEmpty() && !"/".equals(path))
                || uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("Jira URL is not an origin");
        }
        return uri;
    }

    private static boolean isLoginFailure(HttpResponse<?> response) {
        return response.headers().firstValue("X-Seraph-LoginReason")
                .map(value -> value.toUpperCase(java.util.Locale.ROOT)
                        .contains("AUTHENTICATION_DENIED"))
                .orElse(false);
    }

    private static JiraFetchResult mapStatus(int status) {
        if (status == 401) {
            return new JiraFetchResult.AuthFailed();
        }
        if (status == 403 || status == 404) {
            return new JiraFetchResult.NotFound(status);
        }
        return null;
    }

    private static boolean isSuccess(int status) {
        return status >= 200 && status < 300;
    }

    private static JiraFetchResult invalidResponse() {
        return new JiraFetchResult.TransportFailed(FailureKind.INVALID_RESPONSE, 1);
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        while (current instanceof ExecutionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static boolean isBodyTooLarge(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof CappedBodySubscriber.BodyTooLargeException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static FailureKind failureKind(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof HttpTimeoutException || current instanceof TimeoutException) {
                return FailureKind.TIMEOUT;
            }
            if (current instanceof IOException) {
                return FailureKind.CONNECTION;
            }
            current = current.getCause();
        }
        return FailureKind.OTHER;
    }

    private static HttpClient newHttpClient() {
        return HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    private static Predicate<URI> defaultOriginPredicate() {
        return candidate -> {
            try {
                return OriginPolicy.loadDefault().allows(candidate);
            } catch (IOException exception) {
                return false;
            }
        };
    }

    private static Duration requirePositive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    private record RequestResult(
            Optional<HttpResponse<byte[]>> response,
            Optional<JiraFetchResult> failure) {

        private static RequestResult response(HttpResponse<byte[]> response) {
            return new RequestResult(Optional.of(response), Optional.empty());
        }

        private static RequestResult failure(JiraFetchResult failure) {
            return new RequestResult(Optional.empty(), Optional.of(failure));
        }
    }
}
