package docsync.testsupport;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TreeSnapshotTest {

    @TempDir
    Path root;

    @Test
    void detectsAnAddedFile() throws IOException {
        TreeSnapshot before = TreeSnapshot.capture(root);
        Files.writeString(root.resolve("added.md"), "synthetic");

        assertTrue(TreeSnapshot.capture(root).changedPaths(before).contains(Path.of("added.md")));
    }

    @Test
    void detectsARemovedFile() throws IOException {
        Path file = Files.writeString(root.resolve("removed.md"), "synthetic");
        TreeSnapshot before = TreeSnapshot.capture(root);
        Files.delete(file);

        assertTrue(before.changedPaths(TreeSnapshot.capture(root)).contains(Path.of("removed.md")));
    }

    @Test
    void detectsARewriteEvenWhenThePathIsUnchanged() throws IOException {
        Path file = Files.writeString(root.resolve("rewritten.md"), "before");
        TreeSnapshot before = TreeSnapshot.capture(root);
        Files.writeString(file, "after!");

        assertTrue(before.changedPaths(TreeSnapshot.capture(root)).contains(Path.of("rewritten.md")));
    }

    @Test
    void detectsATimestampOnlyTouch() throws IOException {
        Path file = Files.writeString(root.resolve("touched.md"), "unchanged");
        TreeSnapshot before = TreeSnapshot.capture(root);
        FileTime oldTime = Files.getLastModifiedTime(file);
        Files.setLastModifiedTime(file, FileTime.fromMillis(oldTime.toMillis() + 5_000));

        assertTrue(before.changedPaths(TreeSnapshot.capture(root)).contains(Path.of("touched.md")));
    }

    @Test
    void considersAnUnchangedTreeEqual() throws IOException {
        Files.writeString(root.resolve("unchanged.md"), "synthetic");
        TreeSnapshot before = TreeSnapshot.capture(root);

        assertTrue(before.isUnchangedComparedTo(TreeSnapshot.capture(root)));
        assertFalse(before.changedPaths(TreeSnapshot.capture(root)).contains(Path.of("unchanged.md")));
    }
}
