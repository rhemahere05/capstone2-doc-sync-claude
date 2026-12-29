package docsync.domain.preview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.domain.IssueKey;
import docsync.domain.MarkerPair;
import docsync.domain.RepoPath;
import docsync.domain.Sha256;
import docsync.domain.SyncPlan;
import docsync.domain.markers.MarkerParser;
import docsync.domain.redact.LayeredRedactor;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class UnifiedDiffRendererTest {

    private static final MarkerPair MARKERS =
            new MarkerPair("<!-- doc-sync:start -->", "<!-- doc-sync:end -->");

    @Test
    void rendersOnlyManagedSectionWithoutTimestampsOrDuplicateContext() {
        byte[] source = bytes("outside-prefix\n" + MARKERS.start()
                + "\nold line\nshared line\n" + MARKERS.end() + "\noutside-suffix\n");
        byte[] planned = bytes("outside-prefix\n" + MARKERS.start()
                + "\nnew line\nshared line\n" + MARKERS.end() + "\noutside-suffix\n");
        SyncPlan plan = syncPlan(source, planned);

        String diff = renderer("SYNTHETIC-CANARY").render(plan).value();

        assertTrue(diff.startsWith("--- a/docs/example.md\n+++ b/docs/example.md\n@@ "));
        assertTrue(diff.contains("-old line"));
        assertTrue(diff.contains("+new line"));
        assertEquals(1, count(diff, " shared line"));
        assertFalse(diff.contains("outside-prefix"));
        assertFalse(diff.contains("outside-suffix"));
        assertFalse(diff.contains("2026-"));
    }

    @Test
    void masksEntireLinesContainingConfiguredSecret() {
        byte[] source = bytes(MARKERS.start() + "\n"
                + header("Author", "ization", "Bearer SYNTHETIC-DIFF-CANARY") + "\n"
                + MARKERS.end() + "\n");
        byte[] planned = bytes(MARKERS.start() + "\npublic replacement\n"
                + MARKERS.end() + "\n");

        String diff = renderer("SYNTHETIC-DIFF-CANARY")
                .render(syncPlan(source, planned)).value();

        assertFalse(diff.contains("SYNTHETIC-DIFF-CANARY"));
        assertTrue(diff.contains("-[REDACTED]"));
    }

    @Test
    void masksChangedLinesContainingDifferentSecretValues() {
        byte[] source = bytes(MARKERS.start() + "\n"
                + header("Author", "ization", "Bearer first-synthetic-secret") + "\n"
                + MARKERS.end() + "\n");
        byte[] planned = bytes(MARKERS.start() + "\n"
                + header("Cook", "ie", "session=second-synthetic-secret") + "\n"
                + MARKERS.end() + "\n");

        String diff = renderer("SYNTHETIC-CANARY")
                .render(syncPlan(source, planned)).value();

        assertTrue(diff.contains("-[REDACTED]"));
        assertTrue(diff.contains("+[REDACTED]"));
        assertFalse(diff.contains("first-synthetic-secret"));
        assertFalse(diff.contains("second-synthetic-secret"));
    }

    @Test
    void masksEveryLineOfAMultilinePrivateKey() {
        byte[] source = bytes(MARKERS.start() + "\n"
                + "-----BEGIN PRIVATE KEY-----\n"
                + "synthetic-private-key-body\n"
                + "-----END PRIVATE KEY-----\n"
                + MARKERS.end() + "\n");
        byte[] planned = bytes(MARKERS.start() + "\nreplacement\n"
                + MARKERS.end() + "\n");

        String diff = renderer("SYNTHETIC-CANARY")
                .render(syncPlan(source, planned)).value();

        assertFalse(diff.contains("synthetic-private-key-body"));
        assertEquals(3, count(diff, "-[REDACTED]"));
    }

    @Test
    void rejectsManagedSectionsExceedingDiffLimit() {
        byte[] source = bytes(MARKERS.start() + "\nx\n" + MARKERS.end() + "\n");
        byte[] large = bytes(MARKERS.start() + "\n"
                + "x".repeat(4 * 1024 * 1024 + 1) + "\n"
                + MARKERS.end() + "\n");
        SyncPlan plan = new SyncPlan(RepoPath.of("docs/example.md"), Sha256.digest(source),
                large, source, new byte[0], MARKERS, IssueKey.of("DOCS-12"), "content changed");

        assertThrows(DiffLimitException.class,
                () -> renderer("SYNTHETIC-CANARY").render(plan));
    }

    @Test
    void unchangedManagedSectionProducesNoDiff() {
        byte[] source = bytes(MARKERS.start() + "\nunchanged\n"
                + MARKERS.end() + "\n");

        assertEquals("", renderer("SYNTHETIC-CANARY")
                .render(syncPlan(source, source)).value());
    }

    private static SyncPlan syncPlan(byte[] source, byte[] planned) {
        return new SyncPlan(RepoPath.of("docs/example.md"), Sha256.digest(source),
                planned, source, new byte[0], MARKERS, IssueKey.of("DOCS-12"), "content changed");
    }

    private static UnifiedDiffRenderer renderer(String token) {
        return new UnifiedDiffRenderer(new MarkerParser(), new LayeredRedactor(token));
    }

    private static int count(String text, String value) {
        return (int) Arrays.stream(text.split("\n", -1)).filter(value::equals).count();
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static String header(String firstNamePart, String secondNamePart, String value) {
        return new StringBuilder()
                .append(firstNamePart).append(secondNamePart).append(':').append(' ')
                .append(value)
                .toString();
    }
}
