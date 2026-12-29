package docsync.domain.markers;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.domain.MarkerPair;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class MarkerParserTest {

    private static final MarkerPair MARKERS =
            new MarkerPair("<!-- doc-sync:start -->", "<!-- doc-sync:end -->");
    private final MarkerParser parser = new MarkerParser();

    @Test
    void parsesLfCrLfMixedAndFinalNewlineMetadata() {
        DocumentLayout lf = parser.parse(bytes(MARKERS.start() + "\nbody\n" + MARKERS.end() + "\n"), MARKERS);
        DocumentLayout crlf =
                parser.parse(bytes(MARKERS.start() + "\r\nbody\r\n" + MARKERS.end()), MARKERS);
        DocumentLayout mixed =
                parser.parse(bytes(MARKERS.start() + "\r\nbody\n" + MARKERS.end()), MARKERS);

        assertEquals(DocumentLayout.LineEnding.LF, lf.lineEnding());
        assertTrue(lf.finalNewline());
        assertEquals(DocumentLayout.LineEnding.CRLF, crlf.lineEnding());
        assertFalse(crlf.finalNewline());
        assertEquals(DocumentLayout.LineEnding.MIXED, mixed.lineEnding());
    }

    @Test
    void preservesBomAndReportsMarkerLineOffsets() {
        byte[] content = bytes(MARKERS.start() + "\r\nbody\r\n" + MARKERS.end());
        byte[] bomContent = new byte[content.length + 3];
        bomContent[0] = (byte) 0xEF;
        bomContent[1] = (byte) 0xBB;
        bomContent[2] = (byte) 0xBF;
        System.arraycopy(content, 0, bomContent, 3, content.length);

        DocumentLayout layout = parser.parse(bomContent, MARKERS);
        DocumentLayout.MarkerSpan span = layout.markerSpan().orElseThrow();

        assertTrue(layout.hasBom());
        assertArrayEquals(bytes("body\r\n"), layout.sectionBytes());
        assertEquals(0, span.startLineStart());
        assertEquals(bytes(MARKERS.start() + "\r\n").length + 3, span.startLineEnd());
    }

    @Test
    void recognizesEndMarkerWithoutFinalNewline() {
        DocumentLayout layout =
                parser.parse(bytes(MARKERS.start() + "\nbody\n" + MARKERS.end()), MARKERS);

        assertFalse(layout.finalNewline());
        assertEquals(MARKERS.end(), new String(
                Arrays.copyOfRange(layout.bytes(), layout.markerSpan().orElseThrow().endMarkerStart(),
                        layout.bytes().length), StandardCharsets.UTF_8));
    }

    @Test
    void markersInsideFencedCodeAreIgnored() {
        String content = "```md\n" + MARKERS.start() + "\n" + MARKERS.end()
                + "\n```\nordinary text\n";
        assertTrue(parser.parse(bytes(content), MARKERS).markerSpan().isEmpty());
    }

    @Test
    void acceptsCustomMarkerPair() {
        MarkerPair custom = new MarkerPair("START", "END");
        assertTrue(parser.parse(bytes("START\nvalue\nEND"), custom).markerSpan().isPresent());
    }

    @Test
    void noMarkersIsNotAParseFailure() {
        assertTrue(parser.parse(bytes("# No managed section\n"), MARKERS).markerSpan().isEmpty());
    }

    @ParameterizedTest
    @MethodSource("malformedMarkerDocuments")
    void rejectsMalformedMarkerDocuments(byte[] content) {
        assertThrows(MarkerParseException.class, () -> parser.parse(content, MARKERS));
    }

    @Test
    void rejectsInvalidUtf8() {
        byte[] invalid = {(byte) 0xC3, 0x28};
        assertThrows(MarkerParseException.class, () -> parser.parse(invalid, MARKERS));
    }

    @Test
    void markerInsideFencedBlockDoesNotSatisfyARequiredPair() {
        String content = "```\n" + MARKERS.start() + "\n"
                + MARKERS.end() + "\n```\n";
        assertTrue(parser.parse(bytes(content), MARKERS).markerSpan().isEmpty());
    }

    private static Stream<Arguments> malformedMarkerDocuments() {
        String start = MARKERS.start();
        String end = MARKERS.end();
        return Stream.of(
                start + "\n",
                end + "\n",
                start + "\n" + start + "\n" + end + "\n",
                end + "\n" + start + "\n",
                " " + start + "\n" + end + "\n",
                start + " \n" + end + "\n",
                start.toUpperCase() + "\n" + end + "\n",
                start + "\r" + end + "\r",
                start + "\n```\nunclosed " + end + "\n",
                "> " + start + "\n" + end + "\n",
                "- " + start + "\n" + end + "\n",
                "<!-- outer comment\n" + start + "\n-->\n" + end + "\n")
                .map(MarkerParserTest::bytes)
                .map(Arguments::of);
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
