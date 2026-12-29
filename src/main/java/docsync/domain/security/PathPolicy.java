package docsync.domain.security;

import docsync.domain.InvalidValueException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public final class PathPolicy {

    private PathPolicy() {
    }

    public static void requireSafe(String value) {
        if (value == null || value.isBlank() || value.contains("..") || value.contains(":")
                || value.startsWith("/") || value.startsWith("\\")) {
            throw new InvalidValueException("Invalid repository-relative path");
        }
        try {
            if (Path.of(value).isAbsolute()) {
                throw new InvalidValueException("Invalid repository-relative path");
            }
        } catch (InvalidPathException exception) {
            throw new InvalidValueException("Invalid repository-relative path");
        }
    }
}
