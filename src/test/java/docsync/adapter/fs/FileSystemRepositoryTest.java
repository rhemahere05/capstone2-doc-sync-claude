package docsync.adapter.fs;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.domain.RepoPath;
import docsync.domain.Sha256;
import docsync.port.RepositoryAccessFailure;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileSystemRepositoryTest {

    @TempDir
    Path root;

    @Test
    void inspectsOnlyEligibleMarkdownAndSortsPaths() throws IOException {
        write("z-last.md", "z");
        write("a-first.MD", "a");
        write(".git/hidden.md", "hidden");
        write("target/generated.md", "generated");
        write("specs/protected.md", "protected");
        write("requirements.md", "protected");
        write("notes.txt", "not markdown");

        var snapshot = new FileSystemRepository(root).inspect(root);

        assertEquals(List.of(RepoPath.of("a-first.MD"), RepoPath.of("z-last.md")),
                snapshot.markdownPaths());
    }

    @Test
    void emptyRepositoryHasNoEligibleDocumentsAndIsNotModified() throws IOException {
        var repository = new FileSystemRepository(root);
        var before = docsync.testsupport.TreeSnapshot.capture(root);

        assertTrue(repository.inspect(root).markdownPaths().isEmpty());
        assertTrue(before.isUnchangedComparedTo(docsync.testsupport.TreeSnapshot.capture(root)));
    }

    @Test
    void readsExactBytesAndComputesSha256() throws IOException {
        byte[] expected = "line one\r\nline two".getBytes(StandardCharsets.UTF_8);
        writeBytes("docs/issue.md", expected);

        var document = new FileSystemRepository(root).read(RepoPath.of("docs/issue.md"));

        assertArrayEquals(expected, document.bytes());
        assertEquals(Sha256.digest(expected), document.sha256());
    }

    @Test
    void refusesProtectedFilesWhenReadDirectly() throws IOException {
        write("requirements.md", "protected");

        assertThrows(RepositoryAccessFailure.class,
                () -> new FileSystemRepository(root).read(RepoPath.of("requirements.md")));
    }

    private void write(String relative, String content) throws IOException {
        writeBytes(relative, content.getBytes(StandardCharsets.UTF_8));
    }

    private void writeBytes(String relative, byte[] content) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.write(file, content);
    }
}
