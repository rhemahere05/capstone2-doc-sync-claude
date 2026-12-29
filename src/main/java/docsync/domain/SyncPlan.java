package docsync.domain;

import java.util.Objects;

public record SyncPlan(RepoPath path, Sha256 expected, byte[] content) {

    public SyncPlan {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(expected, "expected");
        content = Objects.requireNonNull(content, "content").clone();
    }

    @Override
    public byte[] content() {
        return content.clone();
    }
}
