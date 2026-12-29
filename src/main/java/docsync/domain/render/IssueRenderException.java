package docsync.domain.render;

import docsync.domain.Violation;
import java.util.Objects;

public final class IssueRenderException extends IllegalArgumentException {

    private final Violation.Code code;

    public IssueRenderException(Violation.Code code, String message) {
        super(message);
        this.code = Objects.requireNonNull(code, "code");
    }

    public Violation.Code code() {
        return code;
    }
}
