package docsync.domain;

import docsync.domain.markers.DocumentLayout;
import java.util.Objects;

public record ChangeReport(
        RedactedText text,
        IssueKey issueKey,
        RepoPath target,
        DocumentLayout.LineEnding lineEnding,
        boolean finalNewline,
        boolean outsideBytesUnchanged,
        String changeLabel) {

    public ChangeReport {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(issueKey, "issueKey");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(lineEnding, "lineEnding");
        Objects.requireNonNull(changeLabel, "changeLabel");
    }
}
