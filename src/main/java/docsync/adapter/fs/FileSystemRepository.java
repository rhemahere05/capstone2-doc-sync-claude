package docsync.adapter.fs;

import docsync.domain.DocumentSnapshot;
import docsync.domain.RepoPath;
import docsync.domain.RepositorySnapshot;
import docsync.domain.Sha256;
import docsync.port.RepositoryAccessFailure;
import docsync.port.RepositoryInspectionPort;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public final class FileSystemRepository implements RepositoryInspectionPort {

    private static final Set<String> ALWAYS_SKIP = Set.of(".git", "target");
    private static final List<String> PROTECTED_ROOTS = List.of(
            "requirements.md", "architecture.md", "CLAUDE.md", "specs", ".claude", ".git");

    private final Path configuredRoot;
    private final RealPathGuard realPathGuard;

    public FileSystemRepository(Path repositoryRoot) {
        this(repositoryRoot, new RealPathGuard());
    }

    public FileSystemRepository(Path repositoryRoot, RealPathGuard realPathGuard) {
        configuredRoot = Objects.requireNonNull(repositoryRoot, "repositoryRoot")
                .toAbsolutePath().normalize();
        this.realPathGuard = Objects.requireNonNull(realPathGuard, "realPathGuard");
    }

    @Override
    public RepositorySnapshot inspect(Path root) {
        Objects.requireNonNull(root, "root");
        if (!configuredRoot.equals(root.toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("Repository root does not match the configured root");
        }

        try {
            Path realRoot = configuredRoot.toRealPath();
            if (!Files.isDirectory(realRoot)) {
                throw new RepositoryAccessFailure("Repository root is not a directory", null);
            }
            List<RepoPath> markdownPaths = new ArrayList<>();
            Files.walkFileTree(realRoot, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(
                        Path directory, BasicFileAttributes attributes) throws IOException {
                    if (!directory.equals(realRoot)
                            && (attributes.isSymbolicLink() || attributes.isOther()
                            || shouldSkip(realRoot, directory))) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
                        throws IOException {
                    if (!attributes.isRegularFile() || attributes.isSymbolicLink()
                            || attributes.isOther() || shouldSkip(realRoot, file)
                            || !isMarkdown(file)) {
                        return FileVisitResult.CONTINUE;
                    }
                    RepoPath relative = RepoPath.of(realRoot.relativize(file).toString());
                    try {
                        realPathGuard.resolve(realRoot, relative);
                        markdownPaths.add(relative);
                    } catch (SecurityException exception) {
                        return FileVisitResult.CONTINUE;
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
            markdownPaths.sort(Comparator.comparing(
                    path -> path.toString().toLowerCase(Locale.ROOT)));
            return new RepositorySnapshot(markdownPaths);
        } catch (IOException exception) {
            throw new RepositoryAccessFailure("Repository inspection failed", exception);
        }
    }

    @Override
    public DocumentSnapshot read(RepoPath path) {
        Objects.requireNonNull(path, "path");
        try {
            Path file = realPathGuard.resolve(configuredRoot, path);
            byte[] content;
            try (SeekableByteChannel channel = Files.newByteChannel(
                    file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                ByteBuffer buffer = ByteBuffer.allocate(8192);
                while (channel.read(buffer) != -1) {
                    buffer.flip();
                    bytes.write(buffer.array(), buffer.position(), buffer.remaining());
                    buffer.clear();
                }
                content = bytes.toByteArray();
            }
            return new DocumentSnapshot(path, content, Sha256.digest(content));
        } catch (IOException | SecurityException exception) {
            throw new RepositoryAccessFailure("Repository read failed", exception);
        }
    }

    private static boolean shouldSkip(Path root, Path candidate) throws IOException {
        Path relative = root.relativize(candidate);
        for (Path component : relative) {
            if (ALWAYS_SKIP.contains(component.toString().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        if (relative.getNameCount() == 0) {
            return false;
        }
        String first = relative.getName(0).toString().toLowerCase(Locale.ROOT);
        if (PROTECTED_ROOTS.stream().anyMatch(name -> name.toLowerCase(Locale.ROOT).equals(first))) {
            return true;
        }
        for (String protectedName : PROTECTED_ROOTS) {
            Path protectedPath = root.resolve(protectedName);
            if (Files.exists(protectedPath, LinkOption.NOFOLLOW_LINKS)
                    && Files.isSameFile(candidate, protectedPath)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMarkdown(Path path) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".md");
    }
}
