package docsync.domain;

import java.util.List;

public record RepositorySnapshot(List<RepoPath> markdownPaths) {

    public RepositorySnapshot {
        markdownPaths = List.copyOf(markdownPaths);
    }
}
