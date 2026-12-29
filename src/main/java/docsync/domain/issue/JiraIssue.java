package docsync.domain.issue;

import docsync.domain.IssueKey;
import java.util.Objects;
import java.util.Optional;

public record JiraIssue(
        IssueKey key,
        String summary,
        String status,
        String description,
        Optional<String> issueType,
        Optional<String> acceptanceCriteria) {

    public JiraIssue {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(issueType, "issueType");
        Objects.requireNonNull(acceptanceCriteria, "acceptanceCriteria");
    }
}
