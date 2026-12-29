package docsync.domain.plan;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docsync.domain.DocumentSnapshot;
import docsync.domain.IssueKey;
import docsync.domain.MarkerPair;
import docsync.domain.RepoPath;
import docsync.domain.Sha256;
import docsync.domain.SyncPlan;
import docsync.domain.issue.JiraIssue;
import docsync.domain.markers.DocumentLayout;
import docsync.domain.markers.MarkerParser;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ManagedSectionPlannerTest {

    private static final MarkerPair MARKERS =
            new MarkerPair("<!-- doc-sync:start -->", "<!-- doc-sync:end -->");
    private final ManagedSectionPlanner planner = new ManagedSectionPlanner();

    @Test
    void preservesBytesOutsideTheManagedSectionAndKeepsFinalNewlineState() {
        byte[] source = bytes("human prefix\r\n" + MARKERS.start()
                + "\r\n## DOCS-12: Old section\r\n" + MARKERS.end());
        DocumentSnapshot document = document(source);

        SyncPlan plan = planner.plan(document, issue("New content"), MARKERS);
        DocumentLayout before = new MarkerParser().parse(source, MARKERS);
        DocumentLayout after = new MarkerParser().parse(plan.content(), MARKERS);

        assertArrayEquals(
                sourceBytes(source, 0, before.markerSpan().orElseThrow().startLineEnd()),
                sourceBytes(plan.content(), 0, after.markerSpan().orElseThrow().startLineEnd()));
        assertArrayEquals(
                sourceBytes(source, before.markerSpan().orElseThrow().endMarkerStart(), source.length),
                sourceBytes(plan.content(), after.markerSpan().orElseThrow().endMarkerStart(),
                        plan.content().length));
        assertTrue(new String(plan.content(), StandardCharsets.UTF_8).endsWith(MARKERS.end()));
        assertFalse(new String(plan.content(), StandardCharsets.UTF_8).endsWith(MARKERS.end() + "\n"));
    }

    @Test
    void usesTheStartMarkerEndingAndPreservesBomAndMixedLineEndings() {
        byte[] source = concat(
                new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF},
                bytes("before\n" + MARKERS.start() + "\r\n## DOCS-12: Old\n"
                        + MARKERS.end() + "\n"));

        SyncPlan plan = planner.plan(document(source), issue("Replacement"), MARKERS);
        byte[] planned = plan.content();
        DocumentLayout layout = new MarkerParser().parse(planned, MARKERS);

        assertEquals(DocumentLayout.LineEnding.MIXED, layout.lineEnding());
        assertTrue(layout.hasBom());
        assertTrue(new String(layout.sectionBytes(), StandardCharsets.UTF_8).contains("\r\n"));
        assertTrue(new String(planned, StandardCharsets.UTF_8).startsWith("\uFEFFbefore\n"));
    }

    @Test
    void classifiesOnlyLineEndingChangesAndPlanningTheResultIsIdempotent() {
        String rendered = new docsync.domain.render.SectionRenderer().render(issue("Stable"), MARKERS);
        byte[] existing = bytes(MARKERS.start() + "\r\n" + rendered + "\n" + MARKERS.end());

        SyncPlan plan = planner.plan(document(existing), issue("Stable"), MARKERS);
        SyncPlan again = planner.plan(document(plan.content()), issue("Stable"), MARKERS);

        assertEquals("line endings only", plan.changeLabel());
        assertTrue(plan.changed());
        assertFalse(again.changed());
        assertArrayEquals(plan.content(), again.content());
    }

    @Test
    void rejectsAnExistingSectionBoundToAnotherIssue() {
        byte[] source = bytes(MARKERS.start() + "\n## DOCS-9: Another issue\n"
                + MARKERS.end());

        assertThrows(PlanningException.class,
                () -> planner.plan(document(source), issue("New"), MARKERS));
    }

    @Test
    void rejectsTargetWithoutMarkers() {
        assertThrows(PlanningException.class,
                () -> planner.plan(document(bytes("ordinary document")), issue("New"), MARKERS));
    }

    private static JiraIssue issue(String description) {
        return new JiraIssue(IssueKey.of("DOCS-12"), "A summary", "Open", description,
                Optional.of("Story"), Optional.of("A criterion"));
    }

    private static DocumentSnapshot document(byte[] bytes) {
        return new DocumentSnapshot(RepoPath.of("docs/issue.md"), bytes, Sha256.digest(bytes));
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] concat(byte[]... parts) {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        for (byte[] part : parts) {
            output.writeBytes(part);
        }
        return output.toByteArray();
    }

    private static byte[] sourceBytes(byte[] source, int start, int end) {
        return java.util.Arrays.copyOfRange(source, start, end);
    }
}
