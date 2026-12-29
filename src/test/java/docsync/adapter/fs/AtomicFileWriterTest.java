package docsync.adapter.fs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.domain.RepoPath;
import docsync.domain.Sha256;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtomicFileWriterTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void replacesTargetAtomicallyAndLeavesNoTemporaryFile() throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve("success"));
        Path target = Files.writeString(root.resolve("doc.md"), "before");

        new AtomicFileWriter(root).replace(
                RepoPath.of("doc.md"), Sha256.digest("before".getBytes(StandardCharsets.UTF_8)),
                "after".getBytes(StandardCharsets.UTF_8));

        assertEquals("after", Files.readString(target));
        try (var files = Files.list(root)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void detectsConcurrentModificationAndCleansUpTemporaryFile() throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve("race"));
        Path target = Files.writeString(root.resolve("doc.md"), "before");
        AtomicFileWriter writer = new AtomicFileWriter(
                root, new RealPathGuard(), () -> {
                    try {
                        Files.writeString(target, "concurrent edit");
                    } catch (IOException exception) {
                        throw new java.io.UncheckedIOException(exception);
                    }
                });

        assertThrows(IOException.class, () -> writer.replace(
                RepoPath.of("doc.md"), Sha256.digest("before".getBytes(StandardCharsets.UTF_8)),
                "after".getBytes(StandardCharsets.UTF_8)));

        assertEquals("concurrent edit", Files.readString(target));
        try (var files = Files.list(root)) {
            var paths = files.toList();
            assertEquals(1, paths.size());
            assertTrue(paths.stream().anyMatch(path ->
                    path.getFileName().toString().equals("doc.md")));
        }
    }
}
