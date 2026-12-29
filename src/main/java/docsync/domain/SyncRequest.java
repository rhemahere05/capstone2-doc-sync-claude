package docsync.domain;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

public record SyncRequest(
        Path repositoryRoot,
        IssueKey issueKey,
        Optional<RepoPath> target,
        MarkerPair markers,
        boolean apply) {

    public SyncRequest {
        Objects.requireNonNull(repositoryRoot, "repositoryRoot");
        Objects.requireNonNull(issueKey, "issueKey");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(markers, "markers");
    }
}
