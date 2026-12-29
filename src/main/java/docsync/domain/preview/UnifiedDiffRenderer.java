package docsync.domain.preview;

import docsync.domain.RedactedText;
import docsync.domain.SyncPlan;
import docsync.domain.SecretFinding;
import docsync.domain.markers.DocumentLayout;
import docsync.domain.markers.MarkerParser;
import docsync.domain.redact.LayeredRedactor;
import docsync.domain.redact.RedactionLimitException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public final class UnifiedDiffRenderer {

    private static final int MAX_SECTION_BYTES = 4 * 1024 * 1024;
    private static final int CONTEXT_LINES = 3;

    private final MarkerParser markerParser;
    private final LayeredRedactor redactor;

    public UnifiedDiffRenderer(MarkerParser markerParser, LayeredRedactor redactor) {
        this.markerParser = Objects.requireNonNull(markerParser, "markerParser");
        this.redactor = Objects.requireNonNull(redactor, "redactor");
    }

    public RedactedText render(SyncPlan plan) {
        Objects.requireNonNull(plan, "plan");
        DocumentLayout before = markerParser.parse(plan.originalContent(), plan.markers());
        DocumentLayout after = markerParser.parse(plan.content(), plan.markers());
        if (before.markerSpan().isEmpty() || after.markerSpan().isEmpty()) {
            throw new IllegalArgumentException("Cannot diff a document without markers");
        }
        byte[] oldSection = before.sectionBytes();
        byte[] newSection = after.sectionBytes();
        if (oldSection.length > MAX_SECTION_BYTES || newSection.length > MAX_SECTION_BYTES) {
            throw new DiffLimitException("Managed section exceeds the preview diff size limit");
        }
        if (Arrays.equals(oldSection, newSection)) {
            return redactor.redact("");
        }

        List<DiffLine> oldLines = maskLines(decode(oldSection));
        List<DiffLine> newLines = maskLines(decode(newSection));
        int prefix = commonPrefix(oldLines, newLines);
        int suffix = commonSuffix(oldLines, newLines, prefix);
        int oldStart = Math.max(0, prefix - CONTEXT_LINES);
        int newStart = oldStart;
        int oldEnd = Math.min(oldLines.size(), oldLines.size() - suffix + CONTEXT_LINES);
        int newEnd = Math.min(newLines.size(), newLines.size() - suffix + CONTEXT_LINES);
        int oldCount = oldEnd - oldStart;
        int newCount = newEnd - newStart;

        String path = safePath(plan.path().toString());
        StringBuilder diff = new StringBuilder();
        diff.append("--- a/").append(path).append('\n')
                .append("+++ b/").append(path).append('\n')
                .append("@@ -").append(hunkStart(oldStart, oldCount))
                .append(" +").append(hunkStart(newStart, newCount)).append(" @@\n");
        appendDiffLines(diff, oldLines, newLines, oldStart, prefix, suffix, newEnd);
        return redactor.redact(diff.toString());
    }

    private List<DiffLine> maskLines(String text) {
        List<TextLine> lines = splitLines(text);
        boolean[] affected = new boolean[lines.size()];
        List<SecretFinding> findings;
        try {
            findings = redactor.scan(text);
        } catch (RedactionLimitException exception) {
            throw new DiffLimitException("Managed section exceeds redaction scan limits");
        }
        for (SecretFinding finding : findings) {
            for (int index = 0; index < lines.size(); index++) {
                TextLine line = lines.get(index);
                if (finding.start() < line.endWithTerminator()
                        && finding.end() > line.start()) {
                    affected[index] = true;
                }
            }
        }
        List<DiffLine> result = new ArrayList<>(lines.size());
        for (int index = 0; index < lines.size(); index++) {
            TextLine line = lines.get(index);
            result.add(new DiffLine(line.content(), line.terminator(), affected[index]));
        }
        return result;
    }

    private static void appendDiffLines(
            StringBuilder output,
            List<DiffLine> oldLines,
            List<DiffLine> newLines,
            int start,
            int commonPrefix,
            int commonSuffix,
            int newEnd) {
        for (int index = start; index < commonPrefix; index++) {
            appendLine(output, ' ', oldLines.get(index));
        }
        int oldChangeEnd = oldLines.size() - commonSuffix;
        int newChangeEnd = newLines.size() - commonSuffix;
        for (int index = commonPrefix; index < oldChangeEnd; index++) {
            appendLine(output, '-', oldLines.get(index));
        }
        for (int index = commonPrefix; index < newChangeEnd; index++) {
            appendLine(output, '+', newLines.get(index));
        }
        for (int index = newChangeEnd; index < newEnd; index++) {
            appendLine(output, ' ', newLines.get(index));
        }
    }

    private static void appendLine(StringBuilder output, char prefix, DiffLine line) {
        output.append(prefix).append(line.displayText()).append('\n');
    }

    private static int commonPrefix(List<DiffLine> oldLines, List<DiffLine> newLines) {
        int count = 0;
        while (count < oldLines.size() && count < newLines.size()
                && oldLines.get(count).sameSourceLine(newLines.get(count))) {
            count++;
        }
        return count;
    }

    private static int commonSuffix(
            List<DiffLine> oldLines, List<DiffLine> newLines, int prefix) {
        int count = 0;
        while (oldLines.size() - count > prefix && newLines.size() - count > prefix
                && oldLines.get(oldLines.size() - count - 1)
                .sameSourceLine(newLines.get(newLines.size() - count - 1))) {
            count++;
        }
        return count;
    }

    private static int hunkStart(int start, int count) {
        return count == 0 ? start : start + 1;
    }

    private static String safePath(String path) {
        String normalized = path.replace('\\', '/');
        StringBuilder safe = new StringBuilder(normalized.length());
        for (int index = 0; index < normalized.length(); index++) {
            char character = normalized.charAt(index);
            safe.append(Character.isISOControl(character) ? '_' : character);
        }
        return safe.toString();
    }

    private static String decode(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static List<TextLine> splitLines(String text) {
        List<TextLine> lines = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character != '\r' && character != '\n') {
                continue;
            }
            int end = index;
            String terminator;
            if (character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                terminator = "\r\n";
                index++;
            } else {
                terminator = String.valueOf(character);
            }
            lines.add(new TextLine(text.substring(start, end), terminator, start, index + 1));
            start = index + 1;
        }
        if (start < text.length()) {
            lines.add(new TextLine(text.substring(start), "", start, text.length()));
        }
        return lines;
    }

    private record TextLine(String content, String terminator, int start, int endWithTerminator) {
    }

    private record DiffLine(String content, String terminator, boolean masked) {
        private String displayText() {
            return masked ? "[REDACTED]" : content;
        }

        private boolean sameSourceLine(DiffLine other) {
            return content.equals(other.content) && terminator.equals(other.terminator);
        }
    }
}
