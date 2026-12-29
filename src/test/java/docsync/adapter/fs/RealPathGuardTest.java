package docsync.adapter.fs;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import docsync.domain.RepoPath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RealPathGuardTest {

    @TempDir
    Path tempDir;

    private final RealPathGuard guard = new RealPathGuard();

    @Test
    void allowsAnOrdinaryFileInsideTheRepository() throws IOException {
        Path root = Files.createDirectory(tempDir.resolve("repo"));
        Path file = Files.createDirectories(root.resolve("docs")).resolve("target.md");
        Files.writeString(file, "synthetic");

        assertTrue(guard.resolve(root, RepoPath.of("docs/target.md")).equals(file.toRealPath()));
    }

    @Test
    void rejectsPathsOutsideTheRepository() throws IOException {
        Path root = Files.createDirectory(tempDir.resolve("repo"));
        Path outside = Files.writeString(tempDir.resolve("outside.md"), "synthetic");

        assertThrows(IllegalArgumentException.class, () -> RepoPath.of("../outside.md"));
        assertThrows(SecurityException.class, () -> guard.resolve(root, RepoPath.of("missing.md")));
        assertTrue(Files.exists(outside));
    }

    @Test
    void rejectsProtectedFilesAndDirectories() throws IOException {
        Path root = createProtectedFixture();
        for (String path : new String[] {
                "requirements.md", "architecture.md", "CLAUDE.md",
                ".git/config", ".claude/settings.json", "specs/spec.md"
        }) {
            assertThrows(SecurityException.class,
                    () -> guard.resolve(root, RepoPath.of(path)), path);
        }
    }

    @Test
    void rejectsCaseAliasesOfProtectedFiles() throws IOException {
        assumeTrue(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("windows"));
        Path root = createProtectedFixture();
        Path alias = root.resolve("REQUIREMENTS.MD");
        assumeTrue(Files.exists(alias) && Files.isSameFile(alias, root.resolve("requirements.md")),
                "Case-insensitive alias is unavailable");

        assertThrows(SecurityException.class,
                () -> guard.resolve(root, RepoPath.of("REQUIREMENTS.MD")));
    }

    @Test
    void rejectsTrailingDotAliasesOfProtectedFiles() throws IOException {
        assumeTrue(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("windows"));
        Path root = createProtectedFixture();
        Path alias = root.resolve("requirements.md.");
        assumeTrue(Files.exists(alias) && Files.isSameFile(alias, root.resolve("requirements.md")),
                "Trailing-dot alias is unavailable");

        assertThrows(SecurityException.class,
                () -> guard.resolve(root, RepoPath.of("requirements.md.")));
    }

    @Test
    void rejectsAnEightDotThreeAliasWhenTheFileSystemProvidesOne() throws Exception {
        assumeTrue(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("windows"));
        Path root = createProtectedFixture();
        String shortName = shortName(root, "requirements.md");
        assumeTrue(!shortName.equalsIgnoreCase("requirements.md"),
                "8.3 short names are unavailable on this volume");

        assertThrows(SecurityException.class,
                () -> guard.resolve(root, RepoPath.of(shortName)));
    }

    @Test
    void rejectsSymbolicLinksWhenThePlatformAllowsCreatingThem() throws IOException {
        Path root = Files.createDirectory(tempDir.resolve("repo"));
        Path outside = Files.createDirectory(tempDir.resolve("outside"));
        Path outsideFile = Files.writeString(outside.resolve("target.md"), "synthetic");
        Path link = root.resolve("link.md");
        try {
            Files.createSymbolicLink(link, outsideFile);
        } catch (UnsupportedOperationException | IOException | SecurityException exception) {
            assumeTrue(false, "Symbolic links are unavailable: " + exception.getClass().getSimpleName());
        }

        assertThrows(SecurityException.class, () -> guard.resolve(root, RepoPath.of("link.md")));
    }

    @Test
    void rejectsDirectoryJunctionsWhenWindowsAllowsCreatingThem() throws Exception {
        assumeTrue(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("windows"));
        Path root = Files.createDirectory(tempDir.resolve("repo"));
        Path outside = Files.createDirectory(tempDir.resolve("outside"));
        Files.writeString(outside.resolve("target.md"), "synthetic");
        Path junction = root.resolve("linked");
        Process process = new ProcessBuilder(
                "cmd.exe", "/c", "mklink /J \"" + junction + "\" \"" + outside + "\"")
                .redirectErrorStream(true)
                .start();
        byte[] output = process.getInputStream().readAllBytes();
        int exitCode = process.waitFor();
        assumeTrue(exitCode == 0 && Files.exists(junction),
                "Junction creation was unavailable: "
                        + new String(output, StandardCharsets.UTF_8).trim());

        assertThrows(SecurityException.class,
                () -> guard.resolve(root, RepoPath.of("linked/target.md")));
    }

    private Path createProtectedFixture() throws IOException {
        Path root = Files.createDirectory(tempDir.resolve("repo"));
        for (String file : new String[] {"requirements.md", "architecture.md", "CLAUDE.md"}) {
            Files.writeString(root.resolve(file), "synthetic");
        }
        Files.createDirectories(root.resolve(".git"));
        Files.writeString(root.resolve(".git/config"), "synthetic");
        Files.createDirectories(root.resolve(".claude"));
        Files.writeString(root.resolve(".claude/settings.json"), "synthetic");
        Files.createDirectories(root.resolve("specs"));
        Files.writeString(root.resolve("specs/spec.md"), "synthetic");
        return root;
    }

    private static String shortName(Path root, String fileName) throws Exception {
        Process process = new ProcessBuilder(
                "cmd.exe", "/c", "for %I in (" + fileName + ") do @echo %~sI")
                .directory(root.toFile())
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        int exitCode = process.waitFor();
        assumeTrue(exitCode == 0 && !output.isBlank(),
                "Could not query the short file name");
        return Path.of(output).getFileName().toString();
    }
}
