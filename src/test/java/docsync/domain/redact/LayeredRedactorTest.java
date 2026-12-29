package docsync.domain.redact;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.domain.SecretFinding;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class LayeredRedactorTest {

    private static final String TOKEN = "SYNTHETIC-JIRA-TOKEN-4831";

    @ParameterizedTest
    @MethodSource("encodedCanaries")
    void findsCanaryInSupportedEncodings(String encoded, String redactedValue) {
        LayeredRedactor redactor = new LayeredRedactor(TOKEN);

        String context = "prefix " + encoded + " suffix";
        List<SecretFinding> findings = redactor.scan(context);

        assertFalse(findings.isEmpty());
        assertEquals("prefix " + redactedValue + " suffix", redactor.redact(context).value());
    }

    @Test
    void scansCredentialPatternsAndMultilinePrivateKeys() {
        LayeredRedactor redactor = new LayeredRedactor("SYNTHETIC-JIRA-TOKEN");
        String content = header("Author", "ization", "Bearer synthetic-credential") + "\n"
                + header("Cook", "ie", "session=SYNTHETIC-COOKIE") + "\n"
                + "Basic U1lOVEhFVElDLUNSRURFTlRJQUw=\n"
                + "-----BEGIN PRIVATE KEY-----\nSYNTHETIC-KEY-DATA\n"
                + "-----END PRIVATE KEY-----\napi_token=SYNTHETIC-ASSIGNMENT";

        List<SecretFinding> findings = redactor.scan(content);

        assertTrue(findings.stream().anyMatch(f -> f.kind() == SecretFinding.Kind.AUTHORIZATION_HEADER));
        assertTrue(findings.stream().anyMatch(f -> f.kind() == SecretFinding.Kind.COOKIE_HEADER));
        assertTrue(findings.stream().anyMatch(f -> f.kind() == SecretFinding.Kind.BEARER_CREDENTIAL));
        assertTrue(findings.stream().anyMatch(f -> f.kind() == SecretFinding.Kind.BASIC_CREDENTIAL));
        assertTrue(findings.stream().anyMatch(f -> f.kind() == SecretFinding.Kind.PRIVATE_KEY));
        assertTrue(findings.stream().anyMatch(f -> f.kind() == SecretFinding.Kind.TOKEN_ASSIGNMENT));
    }

    private static String header(String firstNamePart, String secondNamePart, String value) {
        return new StringBuilder()
                .append(firstNamePart).append(secondNamePart).append(':').append(' ')
                .append(value)
                .toString();
    }

    @Test
    void triesBase64OffsetsAndJoinsWrappedRuns() {
        String base64 = Base64.getEncoder().withoutPadding()
                .encodeToString(TOKEN.getBytes(StandardCharsets.UTF_8));
        LayeredRedactor redactor = new LayeredRedactor(TOKEN);

        for (int offset = 0; offset < 4; offset++) {
            assertFalse(redactor.scan("A".repeat(offset) + base64).isEmpty());
        }
        assertFalse(redactor.scan(base64.substring(0, 12) + "\r\n"
                + base64.substring(12)).isEmpty());
    }

    @Test
    void discardsInvalidUtf8DecoderResults() {
        String invalidUtf8 = Base64.getEncoder().encodeToString(new byte[] {(byte) 0xFF, (byte) 0xFE});
        assertTrue(new LayeredRedactor(TOKEN).scan(invalidUtf8).isEmpty());
    }

    @Test
    void allowsOneMiBCommitHashInput() {
        String hashes = "0123456789012345678901234567890123456789\n".repeat(25_600);

        assertTrue(new LayeredRedactor(TOKEN).scan(hashes).isEmpty());
    }

    @Test
    void failsIfAThirdDecodedLayerProducesMoreCandidates() {
        String encoded = TOKEN;
        for (int index = 0; index < 4; index++) {
            encoded = Base64.getEncoder().encodeToString(encoded.getBytes(StandardCharsets.UTF_8));
        }
        String overDepth = encoded;

        assertThrows(RedactionLimitException.class,
                () -> new LayeredRedactor(TOKEN).scan(overDepth));
    }

    @Test
    void failsWhenDecodedTextExceedsFourMib() {
        String oversized = Base64.getEncoder().encodeToString(
                "a".repeat(4 * 1024 * 1024 + 1).getBytes(StandardCharsets.UTF_8));

        assertThrows(RedactionLimitException.class,
                () -> new LayeredRedactor(TOKEN).scan(oversized));
    }

    @Test
    void returnsOriginalTextWhenNoFindingExists() {
        String safe = "A synthetic project description.";
        assertEquals(safe, new LayeredRedactor(TOKEN).redact(safe).value());
    }

    private static Stream<Arguments> encodedCanaries() {
        String percent = percentEncode(TOKEN);
        String unicode = unicodeEncode(TOKEN);
        String html = htmlEncode(TOKEN);
        String hex = hexEncode(TOKEN);
        String base64 = Base64.getEncoder().withoutPadding()
                .encodeToString(TOKEN.getBytes(StandardCharsets.UTF_8));
        String base64Url = Base64.getUrlEncoder().withoutPadding()
                .encodeToString((TOKEN + "\u00fb").getBytes(StandardCharsets.UTF_8));
        String combined = percentEncode(base64);
        String invisible = String.join("\u200B", TOKEN.split(""));
        String json = "{\"token\":\"" + unicode + "\"}";
        return Stream.concat(
                Stream.of(percent, unicode, html, hex, base64, base64Url, combined, invisible)
                        .map(encoded -> Arguments.of(encoded, "[REDACTED]")),
                Stream.of(Arguments.of(json, "{\"token\":\"[REDACTED]\"}")));
    }

    private static String percentEncode(String value) {
        StringBuilder encoded = new StringBuilder();
        for (byte valueByte : value.getBytes(StandardCharsets.UTF_8)) {
            encoded.append('%').append(String.format("%02X", valueByte & 0xFF));
        }
        return encoded.toString();
    }

    private static String unicodeEncode(String value) {
        StringBuilder encoded = new StringBuilder();
        for (char character : value.toCharArray()) {
            encoded.append(String.format("\\u%04x", (int) character));
        }
        return encoded.toString();
    }

    private static String htmlEncode(String value) {
        StringBuilder encoded = new StringBuilder();
        for (char character : value.toCharArray()) {
            encoded.append("&#x").append(Integer.toHexString(character)).append(';');
        }
        return encoded.toString();
    }

    private static String hexEncode(String value) {
        StringBuilder encoded = new StringBuilder();
        for (byte valueByte : value.getBytes(StandardCharsets.UTF_8)) {
            encoded.append(String.format("%02x", valueByte & 0xFF));
        }
        return encoded.toString();
    }
}
