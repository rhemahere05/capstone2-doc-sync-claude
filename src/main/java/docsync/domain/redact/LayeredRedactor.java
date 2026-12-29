package docsync.domain.redact;

import docsync.domain.RedactedText;
import docsync.domain.SecretFinding;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;

public final class LayeredRedactor {

    private static final int MAX_DECODE_DEPTH = 3;
    private static final long MAX_DECODED_BYTES = 4L * 1024L * 1024L;
    private static final String REDACTED = "[REDACTED]";

    private final List<SecretPatterns.PatternSpec> patterns;

    public LayeredRedactor() {
        this(System.getenv("JIRA_PAT"));
    }

    public LayeredRedactor(String knownToken) {
        patterns = SecretPatterns.forKnownToken(knownToken);
    }

    public List<SecretFinding> scan(String text) {
        Objects.requireNonNull(text, "text");
        ArrayDeque<Candidate> pending = new ArrayDeque<>();
        Set<CandidateKey> seen = new HashSet<>();
        List<SecretFinding> findings = new ArrayList<>();
        int[] identityMap = new int[text.length() + 1];
        for (int index = 0; index <= text.length(); index++) {
            identityMap[index] = index;
        }
        Candidate initial = new Candidate(text, 0, identityMap, false);
        pending.add(initial);
        seen.add(new CandidateKey(initial));
        long decodedBytes = 0;

        while (!pending.isEmpty()) {
            Candidate candidate = pending.removeFirst();
            scanCandidate(candidate, findings);
            for (Decoders.Decoded decoded : Decoders.decode(candidate.text())) {
                long utf8Size = validUtf8Size(decoded.text());
                if (utf8Size < 0) {
                    continue;
                }
                int[] sourceMap = compose(candidate.sourceMap(), decoded.sourceMap());
                Candidate child = new Candidate(
                        decoded.text(), candidate.depth() + 1, sourceMap,
                        candidate.wholeSpan() || decoded.wholeSpan());
                CandidateKey key = new CandidateKey(child);
                if (!seen.add(key)) {
                    continue;
                }
                decodedBytes += utf8Size;
                if (decodedBytes > MAX_DECODED_BYTES) {
                    throw new RedactionLimitException("Decoded text size limit exceeded");
                }
                if (candidate.depth() >= MAX_DECODE_DEPTH) {
                    throw new RedactionLimitException("Decoding depth limit exceeded");
                }
                pending.addLast(child);
            }
        }
        return List.copyOf(new LinkedHashSet<>(findings));
    }

    public RedactedText redact(String text) {
        Objects.requireNonNull(text, "text");
        List<SecretFinding> ordered = new ArrayList<>(scan(text));
        ordered.sort(Comparator.comparingInt(SecretFinding::start)
                .thenComparing(Comparator.comparingInt(SecretFinding::end).reversed()));

        List<Range> ranges = new ArrayList<>();
        for (SecretFinding finding : ordered) {
            if (ranges.isEmpty() || finding.start() > ranges.get(ranges.size() - 1).end()) {
                ranges.add(new Range(finding.start(), finding.end()));
            } else {
                Range previous = ranges.remove(ranges.size() - 1);
                ranges.add(new Range(previous.start(), Math.max(previous.end(), finding.end())));
            }
        }

        StringBuilder result = new StringBuilder(text.length());
        int previous = 0;
        for (Range range : ranges) {
            result.append(text, previous, range.start()).append(REDACTED);
            previous = range.end();
        }
        result.append(text, previous, text.length());
        return RedactedText.fromRedactor(result.toString());
    }

    private void scanCandidate(Candidate candidate, List<SecretFinding> findings) {
        for (SecretPatterns.PatternSpec spec : patterns) {
            Matcher matcher = spec.pattern().matcher(candidate.text());
            while (matcher.find()) {
                int start = candidate.wholeSpan()
                        ? candidate.sourceMap()[0] : candidate.sourceMap()[matcher.start()];
                int end = candidate.wholeSpan()
                        ? candidate.sourceMap()[candidate.text().length()]
                        : candidate.sourceMap()[matcher.end()];
                if (end > start) {
                    findings.add(new SecretFinding(spec.kind(), start, end));
                }
            }
        }
    }

    private static int[] compose(int[] parentMap, int[] childMap) {
        int[] composed = new int[childMap.length];
        for (int index = 0; index < childMap.length; index++) {
            composed[index] = parentMap[childMap[index]];
        }
        return composed;
    }

    private static long validUtf8Size(String value) {
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(value));
            return encoded.remaining();
        } catch (CharacterCodingException exception) {
            return -1;
        }
    }

    private record Candidate(String text, int depth, int[] sourceMap, boolean wholeSpan) {
    }

    private static final class CandidateKey {
        private final String text;
        private final int[] sourceMap;
        private final boolean wholeSpan;

        private CandidateKey(Candidate candidate) {
            text = candidate.text();
            sourceMap = candidate.sourceMap();
            wholeSpan = candidate.wholeSpan();
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof CandidateKey key)) {
                return false;
            }
            return wholeSpan == key.wholeSpan && text.equals(key.text)
                    && Arrays.equals(sourceMap, key.sourceMap);
        }

        @Override
        public int hashCode() {
            int result = text.hashCode();
            result = 31 * result + Arrays.hashCode(sourceMap);
            return 31 * result + Boolean.hashCode(wholeSpan);
        }
    }

    private record Range(int start, int end) {
    }
}
