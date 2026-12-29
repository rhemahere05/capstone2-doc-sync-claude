package docsync.adapter.fs;

import docsync.domain.RepoPath;
import docsync.domain.Sha256;
import docsync.port.DocumentWritePort;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

public final class AtomicFileWriter implements DocumentWritePort {

    private final Path repositoryRoot;
    private final RealPathGuard realPathGuard;
    private final Runnable beforeFinalCheck;

    public AtomicFileWriter(Path repositoryRoot) {
        this(repositoryRoot, new RealPathGuard(), () -> { });
    }

    AtomicFileWriter(
            Path repositoryRoot, RealPathGuard realPathGuard, Runnable beforeFinalCheck) {
        this.repositoryRoot = Objects.requireNonNull(repositoryRoot, "repositoryRoot")
                .toAbsolutePath().normalize();
        this.realPathGuard = Objects.requireNonNull(realPathGuard, "realPathGuard");
        this.beforeFinalCheck = Objects.requireNonNull(beforeFinalCheck, "beforeFinalCheck");
    }

    @Override
    public void replace(RepoPath path, Sha256 expected, byte[] content) throws IOException {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(expected, "expected");
        byte[] replacement = Objects.requireNonNull(content, "content").clone();
        Path target = realPathGuard.resolve(repositoryRoot, path);
        Path temporary = Files.createTempFile(target.getParent(), ".doc-sync-", ".tmp");
        boolean moved = false;
        try {
            Files.copy(target, temporary,
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            try (FileChannel output = FileChannel.open(temporary,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(replacement);
                while (buffer.hasRemaining()) {
                    output.write(buffer);
                }
                output.force(true);
            }

            beforeFinalCheck.run();
            Path verifiedTarget = realPathGuard.resolve(repositoryRoot, path);
            if (!verifiedTarget.equals(target) || !expected.equals(digest(verifiedTarget))) {
                throw new IOException("Target changed before atomic replacement");
            }
            Files.move(temporary, verifiedTarget,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            moved = true;
        } finally {
            if (!moved) {
                Files.deleteIfExists(temporary);
            }
        }
    }

    private static Sha256 digest(Path path) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
        try (SeekableByteChannel channel = Files.newByteChannel(
                path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer buffer = ByteBuffer.allocate(8192);
            while (channel.read(buffer) != -1) {
                buffer.flip();
                digest.update(buffer);
                buffer.clear();
            }
        }
        return new Sha256(HexFormat.of().formatHex(digest.digest()));
    }
}
