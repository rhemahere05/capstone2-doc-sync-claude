package docsync;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class BuildTest {

    private static final String DOCUMENT =
            "# Synthetic\n\n<!-- doc-sync:start -->\nold\n<!-- doc-sync:end -->\n";

    @Test
    void fixturesKeepTheirExactBytes() throws IOException {
        assertArrayEquals(bytes(DOCUMENT), resource("/fixtures/lf.md"));
        assertArrayEquals(bytes(DOCUMENT.replace("\n", "\r\n")), resource("/fixtures/crlf.md"));
        assertArrayEquals(bytes(DOCUMENT.substring(0, DOCUMENT.length() - 1)),
                resource("/fixtures/no-final-newline.md"));
    }

    @Test
    void jiraTokenNeverReachesTheTestJvm() {
        assertFalse(System.getenv().containsKey("JIRA_PAT"),
                "JIRA_PAT must be removed by surefire");
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream stream = BuildTest.class.getResourceAsStream(name)) {
            assertNotNull(stream, name);
            return stream.readAllBytes();
        }
    }
}
