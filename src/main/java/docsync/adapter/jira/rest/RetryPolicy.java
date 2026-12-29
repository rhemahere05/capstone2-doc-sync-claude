package docsync.adapter.jira.rest;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeoutException;
import java.util.function.DoubleSupplier;

public final class RetryPolicy {

    public static final int MAX_ATTEMPTS = 3;
    public static final Duration MAX_RETRY_AFTER = Duration.ofSeconds(30);

    private final Clock clock;
    private final Sleeper sleeper;
    private final DoubleSupplier jitter;

    public RetryPolicy() {
        this(Clock.systemUTC(), RetryPolicy::sleep, () -> ThreadLocalRandom.current()
                .nextDouble(0.5, 1.5));
    }

    RetryPolicy(Clock clock, Sleeper sleeper, DoubleSupplier jitter) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
        this.jitter = Objects.requireNonNull(jitter, "jitter");
    }

    public boolean isRetryableStatus(int status) {
        return status == 429 || status == 500 || status == 502 || status == 503 || status == 504;
    }

    public boolean isRetryableFailure(Throwable failure) {
        Throwable current = unwrap(Objects.requireNonNull(failure, "failure"));
        while (current != null) {
            if (current instanceof HttpTimeoutException
                    || current instanceof HttpConnectTimeoutException
                    || current instanceof TimeoutException
                    || current instanceof ConnectException
                    || current instanceof SocketException) {
                return true;
            }
            if (current instanceof IOException && isConnectionReset(current.getMessage())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    public boolean waitBeforeRetry(
            int failedAttempt,
            Optional<String> retryAfter,
            Deadline deadline) throws InterruptedException {
        Objects.requireNonNull(retryAfter, "retryAfter");
        Objects.requireNonNull(deadline, "deadline");
        if (failedAttempt < 1 || failedAttempt >= MAX_ATTEMPTS || deadline.isExpired()) {
            return false;
        }
        Optional<Duration> headerDelay = retryAfter.flatMap(this::parseRetryAfter);
        Duration delay = headerDelay.orElseGet(() -> backoffWithJitter(failedAttempt));
        if (delay.compareTo(MAX_RETRY_AFTER) > 0
                || delay.toNanos() >= deadline.remainingNanos()) {
            return false;
        }
        if (!delay.isZero()) {
            sleeper.sleep(delay);
        }
        return !deadline.isExpired();
    }

    private Optional<Duration> parseRetryAfter(String value) {
        String header = value.trim();
        if (header.isEmpty()) {
            return Optional.empty();
        }
        try {
            long seconds = Long.parseLong(header);
            return seconds < 0 ? Optional.empty()
                    : Optional.of(Duration.ofSeconds(seconds));
        } catch (NumberFormatException ignored) {
            try {
                Instant retryAt = ZonedDateTime.parse(
                        header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                Duration delay = Duration.between(clock.instant(), retryAt);
                return Optional.of(delay.isNegative() ? Duration.ZERO : delay);
            } catch (DateTimeParseException exception) {
                return Optional.empty();
            }
        }
    }

    private Duration backoffWithJitter(int failedAttempt) {
        double multiplier = jitter.getAsDouble();
        if (!Double.isFinite(multiplier) || multiplier < 0.5 || multiplier > 1.5) {
            throw new IllegalStateException("Retry jitter is outside the permitted range");
        }
        long baseMillis = failedAttempt == 1 ? 1_000 : 2_000;
        return Duration.ofNanos((long) (baseMillis * 1_000_000d * multiplier));
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static boolean isConnectionReset(String message) {
        if (message == null) {
            return false;
        }
        String normalized = message.toLowerCase(java.util.Locale.ROOT);
        return normalized.contains("connection reset")
                || normalized.contains("connection aborted")
                || normalized.contains("broken pipe");
    }

    private static void sleep(Duration duration) throws InterruptedException {
        long millis = duration.toMillis();
        int nanos = (int) (duration.minusMillis(millis).toNanos());
        Thread.sleep(millis, nanos);
    }

    @FunctionalInterface
    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }
}
