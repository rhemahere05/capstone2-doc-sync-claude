package docsync.domain.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PathPolicyTest {

    @ParameterizedTest
    @CsvSource({"docs/REQ-1.md", "notes.md", "nested/folder/document.md"})
    void acceptsRelativeRepositoryPaths(String value) {
        assertDoesNotThrow(() -> PathPolicy.requireSafe(value));
    }

    @ParameterizedTest
    @CsvSource({"../outside.md", "nested/../outside.md", "C:\\\\outside.md", "/outside.md", "\\\\server\\\\share"})
    void rejectsTraversalDriveAndAbsolutePaths(String value) {
        assertThrows(IllegalArgumentException.class, () -> PathPolicy.requireSafe(value));
    }
}
