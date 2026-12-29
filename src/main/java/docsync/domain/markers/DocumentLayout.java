package docsync.domain.markers;

import java.util.Objects;
import java.util.Optional;

public record DocumentLayout(
        byte[] bytes,
        boolean hasBom,
        LineEnding lineEnding,
        boolean finalNewline,
        Optional<MarkerSpan> markerSpan) {

    public DocumentLayout {
        bytes = Objects.requireNonNull(bytes, "bytes").clone();
        Objects.requireNonNull(lineEnding, "lineEnding");
        Objects.requireNonNull(markerSpan, "markerSpan");
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }

    public byte[] sectionBytes() {
        if (markerSpan.isEmpty()) {
            return new byte[0];
        }
        MarkerSpan span = markerSpan.get();
        return java.util.Arrays.copyOfRange(bytes, span.startLineEnd(), span.endMarkerStart());
    }

    public enum LineEnding {
        LF,
        CRLF,
        MIXED,
        NONE,
        CR_ONLY
    }

    public record MarkerSpan(
            int startLineStart,
            int startLineEnd,
            int endMarkerStart,
            int endLineEnd,
            String startLineTerminator) {

        public MarkerSpan {
            if (startLineStart < 0 || startLineEnd < startLineStart
                    || endMarkerStart < startLineEnd || endLineEnd < endMarkerStart) {
                throw new IllegalArgumentException("Invalid marker span");
            }
            Objects.requireNonNull(startLineTerminator, "startLineTerminator");
        }
    }
}
