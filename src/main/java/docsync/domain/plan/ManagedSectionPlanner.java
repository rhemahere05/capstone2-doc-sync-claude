package docsync.domain.plan;

import docsync.domain.DocumentSnapshot;
import docsync.domain.IssueKey;
import docsync.domain.MarkerPair;
import docsync.domain.SyncPlan;
import docsync.domain.issue.JiraIssue;
import docsync.domain.markers.DocumentLayout;
import docsync.domain.markers.MarkerParseException;
import docsync.domain.markers.MarkerParser;
import docsync.domain.render.SectionRenderer;
import java.io.ByteArrayOutputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

public final class ManagedSectionPlanner {

    private final MarkerParser markerParser;
    private final SectionRenderer sectionRenderer;

    public ManagedSectionPlanner() {
        this(new MarkerParser(), new SectionRenderer());
    }

    public ManagedSectionPlanner(MarkerParser markerParser, SectionRenderer sectionRenderer) {
        this.markerParser = Objects.requireNonNull(markerParser, "markerParser");
        this.sectionRenderer = Objects.requireNonNull(sectionRenderer, "sectionRenderer");
    }

    public SyncPlan plan(DocumentSnapshot document, JiraIssue issue, MarkerPair markers) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(issue, "issue");
        Objects.requireNonNull(markers, "markers");

        DocumentLayout layout;
        try {
            layout = markerParser.parse(document.bytes(), markers);
        } catch (MarkerParseException exception) {
            throw new PlanningException("Target document markers are invalid");
        }
        DocumentLayout.MarkerSpan span = layout.markerSpan()
                .orElseThrow(() -> new PlanningException("Target document has no managed markers"));
        String oldSection = decode(layout.sectionBytes());
        requireKeyBinding(oldSection, issue.key());

        String rendered = sectionRenderer.render(issue, markers);
        String lineEnding = span.startLineTerminator();
        byte[] newSection = (rendered.replace("\n", lineEnding) + lineEnding)
                .getBytes(StandardCharsets.UTF_8);
        byte[] prefix = Arrays.copyOfRange(document.bytes(), 0, span.startLineEnd());
        byte[] suffix = Arrays.copyOfRange(document.bytes(), span.endMarkerStart(), document.bytes().length);
        byte[] content = concatenate(prefix, newSection, suffix);
        String oldPayload = normalizeLineEndings(oldSection);
        if (oldPayload.endsWith("\n")) {
            oldPayload = oldPayload.substring(0, oldPayload.length() - 1);
        }
        String label = oldPayload.equals(normalizeLineEndings(rendered))
                && !Arrays.equals(layout.sectionBytes(), newSection)
                ? "line endings only" : "section updated";
        return new SyncPlan(document.path(), document.sha256(), content, document.bytes(),
                newSection, markers, issue.key(), label);
    }

    private static void requireKeyBinding(String oldSection, IssueKey requestedKey) {
        if (oldSection.isBlank()) {
            return;
        }
        String firstLine = oldSection.split("\\r\\n|\\n|\\r", -1)[0];
        if (!firstLine.startsWith("## " + requestedKey + ":")) {
            throw new PlanningException("Existing managed section belongs to a different issue key");
        }
    }

    private static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException exception) {
            throw new PlanningException("Target document is not valid UTF-8");
        }
    }

    private static String normalizeLineEndings(String value) {
        return value.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static byte[] concatenate(byte[]... parts) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            output.writeBytes(part);
        }
        return output.toByteArray();
    }
}
