package docsync.adapter.fs;

import docsync.domain.RepoPath;
import docsync.domain.security.PathPolicy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class RealPathGuard {

    private static final List<String> PROTECTED_ROOTS = List.of(
            "requirements.md", "architecture.md", "CLAUDE.md", "specs", ".claude", ".git");

    public Path resolve(Path repositoryRoot, RepoPath target) throws IOException {
        Objects.requireNonNull(repositoryRoot, "repositoryRoot");
        Objects.requireNonNull(target, "target");
        PathPolicy.requireSafe(target.value().toString());

        Path root = repositoryRoot.toRealPath();
        if (!Files.isDirectory(root)) {
            throw new SecurityException("Repository root must be a directory");
        }

        Path relative = target.value();
        Path candidate = root.resolve(relative).normalize();
        if (!candidate.startsWith(root)) {
            throw new SecurityException("Target resolves outside the repository");
        }
        rejectLexicallyProtected(relative);

        Path current = root;
        for (Path component : relative) {
            current = current.resolve(component);
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                BasicFileAttributes attributes = Files.readAttributes(
                        current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attributes.isSymbolicLink() || attributes.isOther()) {
                    throw new SecurityException("Target path contains a link or special file");
                }
                rejectProtectedAlias(root, current);
            }
        }

        if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
            throw new SecurityException("Target file does not exist");
        }
        BasicFileAttributes targetAttributes = Files.readAttributes(
                candidate, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!targetAttributes.isRegularFile()) {
            throw new SecurityException("Target must be a regular file");
        }

        Path realTarget = candidate.toRealPath();
        if (!realTarget.startsWith(root)) {
            throw new SecurityException("Target resolves outside the repository");
        }
        rejectProtectedAlias(root, realTarget);
        return realTarget;
    }

    private static void rejectLexicallyProtected(Path relative) {
        String first = relative.getName(0).toString().toLowerCase(Locale.ROOT);
        for (String protectedRoot : PROTECTED_ROOTS) {
            if (first.equals(protectedRoot.toLowerCase(Locale.ROOT))) {
                throw new SecurityException("Target is in a protected repository path");
            }
        }
    }

    private static void rejectProtectedAlias(Path root, Path candidate) throws IOException {
        for (String protectedRoot : PROTECTED_ROOTS) {
            Path protectedPath = root.resolve(protectedRoot);
            if (Files.exists(protectedPath, LinkOption.NOFOLLOW_LINKS)
                    && Files.isSameFile(candidate, protectedPath)) {
                throw new SecurityException("Target is a protected file or directory");
            }
        }
    }
}
