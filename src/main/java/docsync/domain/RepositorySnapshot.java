package docsync.domain;

import java.util.List;
import java.util.Objects;

public record RepositorySnapshot(List<RepoPath> markdownPaths) {

    public RepositorySnapshot {
        markdownPaths = List.copyOf(Objects.requireNonNull(markdownPaths, "markdownPaths"));
    }
}
