package docsync.domain.markers;

import docsync.domain.MarkerPair;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class MarkerParser {

    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private final FenceScanner fenceScanner;

    public MarkerParser() {
        this(new FenceScanner());
    }

    public MarkerParser(FenceScanner fenceScanner) {
        this.fenceScanner = Objects.requireNonNull(fenceScanner, "fenceScanner");
    }

    public DocumentLayout parse(byte[] bytes, MarkerPair markers) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(markers, "markers");
        boolean hasBom = startsWithBom(bytes);
        List<Line> lines = splitLines(bytes, hasBom);
        boolean[] fenced = fenceScanner.fencedLines(lines.stream().map(Line::text).toList());
        List<Integer> starts = new ArrayList<>();
        List<Integer> ends = new ArrayList<>();
        boolean htmlComment = false;

        for (int index = 0; index < lines.size(); index++) {
            Line line = lines.get(index);
            boolean exactStart = line.text().equals(markers.start());
            boolean exactEnd = line.text().equals(markers.end());
            boolean markerLike = exactStart || exactEnd
                    || resemblesMarker(line.text(), markers.start())
                    || resemblesMarker(line.text(), markers.end());

            if (fenced[index]) {
                continue;
            }

            if (markerLike) {
                if (htmlComment) {
                    throw new MarkerParseException("Marker appears inside an HTML comment");
                }
                if (!exactStart && !exactEnd) {
                    throw new MarkerParseException("Marker line does not match exactly");
                }
                if (line.hasListOrQuotePrefix(markers.start(), markers.end())) {
                    throw new MarkerParseException("Marker appears inside a list or quote");
                }
                if (exactStart) {
                    starts.add(index);
                } else {
                    ends.add(index);
                }
            }
            htmlComment = advanceHtmlCommentState(line.text(), htmlComment);
        }

        if (starts.isEmpty() && ends.isEmpty()) {
            return layout(bytes, hasBom, lines, null);
        }
        if (starts.size() != 1 || ends.size() != 1) {
            throw new MarkerParseException("Expected exactly one start and one end marker");
        }
        if (hasCrOnlyEnding(lines)) {
            throw new MarkerParseException("CR-only line endings are not supported");
        }
        int start = starts.get(0);
        int end = ends.get(0);
        if (start >= end) {
            throw new MarkerParseException("End marker must follow the start marker");
        }
        Line startLine = lines.get(start);
        Line endLine = lines.get(end);
        if (startLine.terminator().isEmpty()) {
            throw new MarkerParseException("Start marker must end with a line break");
        }
        DocumentLayout.MarkerSpan span = new DocumentLayout.MarkerSpan(
                startLine.byteStart(), startLine.byteEnd(),
                endLine.byteStart(), endLine.byteEnd(), startLine.terminator());
        return layout(bytes, hasBom, lines, span);
    }

    private static DocumentLayout layout(
            byte[] bytes, boolean hasBom, List<Line> lines, DocumentLayout.MarkerSpan span) {
        int lf = 0;
        int crlf = 0;
        int crOnly = 0;
        for (Line line : lines) {
            if ("\n".equals(line.terminator())) {
                lf++;
            } else if ("\r\n".equals(line.terminator())) {
                crlf++;
            } else if ("\r".equals(line.terminator())) {
                crOnly++;
            }
            if (line.text().indexOf('\r') >= 0) {
                crOnly++;
            }
        }
        DocumentLayout.LineEnding lineEnding;
        if (crOnly > 0) {
            lineEnding = DocumentLayout.LineEnding.CR_ONLY;
        } else if (lf > 0 && crlf > 0) {
            lineEnding = DocumentLayout.LineEnding.MIXED;
        } else if (crlf > 0) {
            lineEnding = DocumentLayout.LineEnding.CRLF;
        } else if (lf > 0) {
            lineEnding = DocumentLayout.LineEnding.LF;
        } else {
            lineEnding = DocumentLayout.LineEnding.NONE;
        }
        boolean finalNewline = bytes.length > 0
                && (bytes[bytes.length - 1] == '\n' || bytes[bytes.length - 1] == '\r');
        return new DocumentLayout(bytes, hasBom, lineEnding, finalNewline,
                java.util.Optional.ofNullable(span));
    }

    private static List<Line> splitLines(byte[] bytes, boolean hasBom) {
        List<Line> lines = new ArrayList<>();
        int lineStart = 0;
        int contentStart = hasBom ? UTF8_BOM.length : 0;
        int index = 0;
        while (index < bytes.length) {
            if (bytes[index] == '\r') {
                boolean crlf = index + 1 < bytes.length && bytes[index + 1] == '\n';
                int lineEnd = index + (crlf ? 2 : 1);
                lines.add(new Line(lineStart, contentStart, index, lineEnd,
                        decode(bytes, contentStart, index), crlf ? "\r\n" : "\r"));
                lineStart = lineEnd;
                contentStart = lineStart;
                index = lineEnd;
            } else if (bytes[index] == '\n') {
                lines.add(new Line(lineStart, contentStart, index, index + 1,
                        decode(bytes, contentStart, index), "\n"));
                lineStart = index + 1;
                contentStart = lineStart;
                index++;
            } else {
                index++;
            }
        }
        if (lineStart < bytes.length || lines.isEmpty()) {
            lines.add(new Line(lineStart, contentStart, bytes.length, bytes.length,
                    decode(bytes, contentStart, bytes.length), ""));
        }
        return lines;
    }

    private static String decode(byte[] bytes, int start, int end) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, start, end - start))
                    .toString();
        } catch (CharacterCodingException exception) {
            throw new MarkerParseException("Document is not valid UTF-8");
        }
    }

    private static boolean startsWithBom(byte[] bytes) {
        return bytes.length >= UTF8_BOM.length
                && bytes[0] == UTF8_BOM[0] && bytes[1] == UTF8_BOM[1] && bytes[2] == UTF8_BOM[2];
    }

    private static boolean hasCrOnlyEnding(List<Line> lines) {
        return lines.stream().anyMatch(line -> "\r".equals(line.terminator()));
    }

    private static boolean resemblesMarker(String line, String marker) {
        if (line.strip().equalsIgnoreCase(marker)) {
            return true;
        }
        String content = removeQuoteOrListPrefixes(line).strip();
        return content.equalsIgnoreCase(marker);
    }

    private static boolean advanceHtmlCommentState(String line, boolean inComment) {
        int index = 0;
        while (index < line.length()) {
            if (!inComment && line.startsWith("<!--", index)) {
                inComment = true;
                index += 4;
            } else if (inComment && line.startsWith("-->", index)) {
                inComment = false;
                index += 3;
            } else {
                index++;
            }
        }
        return inComment;
    }

    private static String removeQuoteOrListPrefixes(String value) {
        String content = value.stripLeading();
        while (true) {
            if (content.startsWith(">")) {
                content = content.substring(1).stripLeading();
            } else if (content.matches("^[-+*]\\s+.*")) {
                content = content.substring(1).stripLeading();
            } else if (content.matches("^\\d+[.)]\\s+.*")) {
                content = content.replaceFirst("^\\d+[.)]\\s+", "");
            } else {
                return content;
            }
        }
    }

    private record Line(
            int byteStart,
            int contentStart,
            int contentEnd,
            int byteEnd,
            String text,
            String terminator) {

        private boolean hasListOrQuotePrefix(String startMarker, String endMarker) {
            String stripped = text.stripLeading();
            boolean hasPrefix = stripped.startsWith(">")
                    || stripped.matches("^[-+*]\\s+.*")
                    || stripped.matches("^\\d+[.)]\\s+.*");
            if (!hasPrefix) {
                return false;
            }
            String content = removeQuoteOrListPrefixes(text).strip();
            return content.equals(startMarker) || content.equals(endMarker);
        }
    }
}
