package docsync.adapter.jira.rest;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

public final class Deadline {

    private final long startedAtNanos;
    private final long timeoutNanos;
    private final LongSupplier ticker;

    private Deadline(Duration timeout, LongSupplier ticker) {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("Deadline timeout must be positive");
        }
        this.timeoutNanos = timeout.toNanos();
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.startedAtNanos = ticker.getAsLong();
    }

    public static Deadline after(Duration timeout) {
        return after(timeout, System::nanoTime);
    }

    static Deadline after(Duration timeout, LongSupplier ticker) {
        return new Deadline(timeout, ticker);
    }

    public long remainingNanos() {
        long elapsed = ticker.getAsLong() - startedAtNanos;
        if (elapsed < 0) {
            return 0;
        }
        return Math.max(0, timeoutNanos - elapsed);
    }

    public Duration remaining() {
        return Duration.ofNanos(remainingNanos());
    }

    public boolean isExpired() {
        return remainingNanos() == 0;
    }

    public long remaining(TimeUnit unit) {
        Objects.requireNonNull(unit, "unit");
        return unit.convert(remainingNanos(), TimeUnit.NANOSECONDS);
    }
}
