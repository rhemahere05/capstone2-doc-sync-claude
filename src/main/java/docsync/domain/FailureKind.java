package docsync.domain;

public enum FailureKind {
    RATE_LIMITED,
    SERVER_ERROR,
    TIMEOUT,
    CONNECTION,
    INVALID_RESPONSE,
    RESPONSE_TOO_LARGE,
    OTHER
}
