package docsync.testsupport;

import docsync.domain.Sha256;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public record TreeSnapshot(Map<Path, Entry> entries) {

    public TreeSnapshot {
        entries = Map.copyOf(entries);
    }

    public static TreeSnapshot capture(Path root) throws IOException {
        Path realRoot = root.toRealPath();
        if (!Files.isDirectory(realRoot)) {
            throw new IllegalArgumentException("Snapshot root must be a directory");
        }

        Map<Path, Entry> entries = new HashMap<>();
        Files.walkFileTree(realRoot, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                if (!directory.equals(realRoot)) {
                    Path relative = realRoot.relativize(directory);
                    // Track directory presence; traversal can affect directory timestamps on Windows.
                    entries.put(relative, new Entry(
                            Sha256.digest(new byte[0]), FileTime.fromMillis(0), Kind.DIRECTORY));
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                byte[] content;
                Kind kind;
                if (attributes.isSymbolicLink()) {
                    content = Files.readSymbolicLink(file).toString().getBytes(StandardCharsets.UTF_8);
                    kind = Kind.SYMBOLIC_LINK;
                } else if (attributes.isRegularFile()) {
                    entries.put(realRoot.relativize(file),
                            new Entry(hashFileWithoutFollowingLinks(file),
                                    attributes.lastModifiedTime(), Kind.FILE));
                    return FileVisitResult.CONTINUE;
                } else {
                    content = new byte[0];
                    kind = Kind.OTHER;
                }
                entries.put(realRoot.relativize(file),
                        new Entry(Sha256.digest(content), attributes.lastModifiedTime(), kind));
                return FileVisitResult.CONTINUE;
            }
        });
        return new TreeSnapshot(entries);
    }

    private static Sha256 hashFileWithoutFollowingLinks(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }

        try (SeekableByteChannel channel = Files.newByteChannel(
                file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer buffer = ByteBuffer.allocate(8192);
            while (channel.read(buffer) != -1) {
                buffer.flip();
                digest.update(buffer);
                buffer.clear();
            }
        }
        return new Sha256(HexFormat.of().formatHex(digest.digest()));
    }

    public Set<Path> changedPaths(TreeSnapshot other) {
        Objects.requireNonNull(other, "other");
        Set<Path> allPaths = new HashSet<>(entries.keySet());
        allPaths.addAll(other.entries.keySet());
        allPaths.removeIf(path -> Objects.equals(entries.get(path), other.entries.get(path)));
        return Set.copyOf(allPaths);
    }

    public boolean isUnchangedComparedTo(TreeSnapshot other) {
        return changedPaths(other).isEmpty();
    }

    public record Entry(Sha256 sha256, FileTime modifiedAt, Kind kind) {
        public Entry {
            Objects.requireNonNull(sha256, "sha256");
            Objects.requireNonNull(modifiedAt, "modifiedAt");
            Objects.requireNonNull(kind, "kind");
        }
    }

    public enum Kind {
        FILE,
        DIRECTORY,
        SYMBOLIC_LINK,
        OTHER
    }
}
