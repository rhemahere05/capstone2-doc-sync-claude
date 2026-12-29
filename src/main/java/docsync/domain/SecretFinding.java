package docsync.domain;

import java.util.Objects;

public record SecretFinding(Kind kind, int start, int end) {

    public SecretFinding {
        Objects.requireNonNull(kind, "kind");
        if (start < 0 || end <= start) {
            throw new InvalidValueException("Invalid secret finding range");
        }
    }

    public enum Kind {
        TOKEN,
        AUTHORIZATION_HEADER,
        COOKIE_HEADER,
        BEARER_CREDENTIAL,
        BASIC_CREDENTIAL,
        PRIVATE_KEY,
        TOKEN_ASSIGNMENT
    }
}
