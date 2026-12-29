package docsync.domain.redact;

public final class RedactionLimitException extends RuntimeException {

    public RedactionLimitException(String message) {
        super(message);
    }
}
