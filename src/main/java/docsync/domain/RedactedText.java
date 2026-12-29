package docsync.domain;

import java.util.Objects;

public final class RedactedText {

    private final String value;

    private RedactedText(String value) {
        this.value = Objects.requireNonNull(value, "value");
    }

    public static RedactedText fromRedactor(String value) {
        return new RedactedText(value);
    }

    public String value() {
        return value;
    }

    @Override
    public String toString() {
        return value;
    }
}
