package docsync.domain;

import java.util.Objects;

public record ChangeReport(RedactedText text) {

    public ChangeReport {
        Objects.requireNonNull(text, "text");
    }
}
