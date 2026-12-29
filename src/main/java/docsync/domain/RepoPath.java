package docsync.domain;

import docsync.domain.security.PathPolicy;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;

public record RepoPath(Path value) {

    public RepoPath {
        Objects.requireNonNull(value, "value");
        PathPolicy.requireSafe(value.toString());
    }

    public static RepoPath of(String value) {
        Objects.requireNonNull(value, "value");
        try {
            return new RepoPath(Path.of(value));
        } catch (InvalidPathException exception) {
            throw new InvalidValueException("Invalid repository-relative path");
        }
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
