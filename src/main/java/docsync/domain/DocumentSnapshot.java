package docsync.domain;

import java.util.Objects;

public record DocumentSnapshot(RepoPath path, byte[] bytes, Sha256 sha256) {

    public DocumentSnapshot {
        Objects.requireNonNull(path, "path");
        bytes = Objects.requireNonNull(bytes, "bytes").clone();
        Objects.requireNonNull(sha256, "sha256");
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }
}
