package docsync.domain;

import java.util.Objects;

public record Violation(Code code, String message) {

    public Violation {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        if (message.isBlank()) {
            throw new InvalidValueException("Violation message must not be blank");
        }
    }

    public enum Code {
        INVALID_ARGUMENT,
        INVALID_PATH,
        INVALID_DOCUMENT,
        INVALID_MARKERS,
        INVALID_ORIGIN,
        INVALID_ENDPOINT,
        SECRET_FOUND,
        MISSING_FIELD,
        AMBIGUOUS_TARGET,
        INTERNAL_ERROR
    }
}
