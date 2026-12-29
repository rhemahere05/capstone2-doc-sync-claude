package docsync.domain.redact;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Decoders {

    private static final Pattern BASE64_RUN = Pattern.compile("[A-Za-z0-9+/=_-]{4,}");
    private static final Pattern HEX_RUN = Pattern.compile(
            "(?<![0-9A-Fa-f])(?:[0-9A-Fa-f]{2}){4,}(?![0-9A-Fa-f])");
    private static final Pattern HTML_ENTITY = Pattern.compile(
            "&(#(?:[xX][0-9A-Fa-f]+|[0-9]+)|amp|lt|gt|quot|apos|colon|sol|equals|period|num|percnt|Tab|NewLine);",
            Pattern.CASE_INSENSITIVE);
    private Decoders() {
    }

    static List<Decoded> decode(String input) {
        LinkedHashSet<Decoded> decoded = new LinkedHashSet<>();
        add(decoded, percentDecode(input));
        add(decoded, unescape(input));
        add(decoded, decodeHtml(input));
        add(decoded, decodeHex(input));
        add(decoded, normalizeInvisible(input));
        addBase64(input, decoded);
        return List.copyOf(decoded);
    }

    private static void add(LinkedHashSet<Decoded> values, Optional<Decoded> value) {
        value.filter(decoded -> !decoded.text().isEmpty()).ifPresent(values::add);
    }

    private static Optional<Decoded> percentDecode(String input) {
        MappedTextBuilder result = new MappedTextBuilder(input.length());
        boolean changed = false;
        int index = 0;
        int plainStart = 0;
        while (index < input.length()) {
            if (input.charAt(index) != '%' || index + 2 >= input.length()
                    || hexValue(input.charAt(index + 1)) < 0
                    || hexValue(input.charAt(index + 2)) < 0) {
                index++;
                continue;
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            int encodedStart = index;
            while (index + 2 < input.length() && input.charAt(index) == '%'
                    && hexValue(input.charAt(index + 1)) >= 0
                    && hexValue(input.charAt(index + 2)) >= 0) {
                bytes.write((hexValue(input.charAt(index + 1)) << 4)
                        | hexValue(input.charAt(index + 2)));
                index += 3;
                changed = true;
            }
            Optional<String> decoded = decodeUtf8(bytes.toByteArray());
            if (decoded.isPresent()) {
                result.appendPlain(input, plainStart, encodedStart);
                result.appendReplacement(decoded.get(), encodedStart, index);
                plainStart = index;
                changed = true;
            }
        }
        result.appendPlain(input, plainStart, input.length());
        return changed
                ? Optional.of(result.toDecoded())
                : Optional.empty();
    }

    private static Optional<Decoded> unescape(String input) {
        MappedTextBuilder result = new MappedTextBuilder(input.length());
        boolean changed = false;
        int plainStart = 0;
        for (int index = 0; index < input.length();) {
            char current = input.charAt(index);
            if (current != '\\' || index + 1 >= input.length()) {
                index++;
                continue;
            }
            char escaped = input.charAt(index + 1);
            String replacement = null;
            int end = index + 2;
            if (escaped == 'u' || escaped == 'x') {
                int digits = escaped == 'u' ? 4 : 2;
                if (index + 2 + digits > input.length()) {
                    index++;
                    continue;
                }
                int codeUnit = parseHex(input, index + 2, digits);
                if (codeUnit < 0) {
                    index++;
                    continue;
                }
                char decoded = (char) codeUnit;
                end = index + 2 + digits;
                if (Character.isHighSurrogate(decoded) && escaped == 'u'
                        && end + 5 < input.length()
                        && input.startsWith("\\u", end)) {
                    int lowUnit = parseHex(input, end + 2, 4);
                    if (lowUnit >= 0 && Character.isLowSurrogate((char) lowUnit)) {
                        replacement = new String(new char[] {decoded, (char) lowUnit});
                        end += 6;
                    }
                }
                if (replacement == null && !Character.isSurrogate(decoded)) {
                    replacement = String.valueOf(decoded);
                }
            } else {
                Character decoded = switch (escaped) {
                    case '\\' -> '\\';
                    case '"' -> '"';
                    case '/' -> '/';
                    case 'b' -> '\b';
                    case 'f' -> '\f';
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    case 't' -> '\t';
                    default -> null;
                };
                if (decoded != null) {
                    replacement = String.valueOf(decoded.charValue());
                }
            }
            if (replacement != null) {
                result.appendPlain(input, plainStart, index);
                result.appendReplacement(replacement, index, end);
                plainStart = end;
                changed = true;
                index = end;
            } else {
                index++;
            }
        }
        result.appendPlain(input, plainStart, input.length());
        return changed
                ? Optional.of(result.toDecoded())
                : Optional.empty();
    }

    private static Optional<Decoded> decodeHtml(String input) {
        Matcher matcher = HTML_ENTITY.matcher(input);
        MappedTextBuilder result = new MappedTextBuilder(input.length());
        int previous = 0;
        boolean changed = false;
        while (matcher.find()) {
            String entity = matcher.group(1);
            Optional<String> replacement = htmlReplacement(entity);
            if (replacement.isEmpty()) {
                continue;
            }
            result.appendPlain(input, previous, matcher.start());
            result.appendReplacement(replacement.get(), matcher.start(), matcher.end());
            previous = matcher.end();
            changed = true;
        }
        if (!changed) {
            return Optional.empty();
        }
        result.appendPlain(input, previous, input.length());
        return Optional.of(result.toDecoded());
    }

    private static Optional<String> htmlReplacement(String entity) {
        if (entity.startsWith("#")) {
            try {
                int codePoint = entity.length() > 2
                        && (entity.charAt(1) == 'x' || entity.charAt(1) == 'X')
                        ? Integer.parseInt(entity.substring(2), 16)
                        : Integer.parseInt(entity.substring(1));
                if (Character.isValidCodePoint(codePoint)
                        && !(codePoint >= Character.MIN_SURROGATE
                        && codePoint <= Character.MAX_SURROGATE)) {
                    return Optional.of(new String(Character.toChars(codePoint)));
                }
            } catch (NumberFormatException ignored) {
                return Optional.empty();
            }
            return Optional.empty();
        }

        return switch (entity.toLowerCase(java.util.Locale.ROOT)) {
            case "amp" -> Optional.of("&");
            case "lt" -> Optional.of("<");
            case "gt" -> Optional.of(">");
            case "quot" -> Optional.of("\"");
            case "apos" -> Optional.of("'");
            case "colon" -> Optional.of(":");
            case "sol" -> Optional.of("/");
            case "equals" -> Optional.of("=");
            case "period" -> Optional.of(".");
            case "num" -> Optional.of("#");
            case "percnt" -> Optional.of("%");
            case "tab" -> Optional.of("\t");
            case "newline" -> Optional.of("\n");
            default -> Optional.empty();
        };
    }

    private static Optional<Decoded> decodeHex(String input) {
        Matcher matcher = HEX_RUN.matcher(input);
        MappedTextBuilder result = new MappedTextBuilder(input.length());
        int previous = 0;
        boolean changed = false;
        while (matcher.find()) {
            String run = matcher.group();
            byte[] bytes = new byte[run.length() / 2];
            for (int index = 0; index < bytes.length; index++) {
                bytes[index] = (byte) ((hexValue(run.charAt(index * 2)) << 4)
                        | hexValue(run.charAt(index * 2 + 1)));
            }
            Optional<String> decoded = decodeUtf8(bytes);
            if (decoded.isEmpty()) {
                continue;
            }
            result.appendPlain(input, previous, matcher.start());
            result.appendReplacement(decoded.get(), matcher.start(), matcher.end());
            previous = matcher.end();
            changed = true;
        }
        if (!changed) {
            return Optional.empty();
        }
        result.appendPlain(input, previous, input.length());
        return Optional.of(result.toDecoded());
    }

    private static void addBase64(String input, LinkedHashSet<Decoded> decoded) {
        Matcher matcher = BASE64_RUN.matcher(input);
        StringBuilder wrappedRun = new StringBuilder();
        int wrappedStart = -1;
        int previousEnd = -1;
        while (matcher.find()) {
            if (previousEnd >= 0 && containsOnlyLineBreaks(input, previousEnd, matcher.start())) {
                wrappedRun.append(matcher.group());
            } else {
                tryBase64Run(wrappedRun.toString(), wrappedStart, previousEnd, decoded);
                wrappedRun.setLength(0);
                wrappedRun.append(matcher.group());
                wrappedStart = matcher.start();
            }
            previousEnd = matcher.end();
        }
        tryBase64Run(wrappedRun.toString(), wrappedStart, previousEnd, decoded);
    }

    private static boolean containsOnlyLineBreaks(String input, int start, int end) {
        if (start == end) {
            return false;
        }
        boolean hasLineBreak = false;
        for (int index = start; index < end; index++) {
            char character = input.charAt(index);
            if (character == '\r' || character == '\n') {
                hasLineBreak = true;
            } else if (character != ' ' && character != '\t') {
                return false;
            }
        }
        return hasLineBreak;
    }

    private static void tryBase64Run(
            String run, int sourceStart, int sourceEnd, LinkedHashSet<Decoded> decoded) {
        for (int offset = 0; offset < 4 && offset < run.length(); offset++) {
            String candidate = run.substring(offset);
            if (candidate.length() < 4) {
                continue;
            }
            int missingPadding = (4 - candidate.length() % 4) % 4;
            candidate += "=".repeat(missingPadding);
            int encodedStart = sourceStart + offset;
            int[] sourceMap = new int[run.length() - offset + 1];
            Arrays.fill(sourceMap, encodedStart);
            sourceMap[sourceMap.length - 1] = sourceEnd;
            decodeBase64(candidate, false).ifPresent(
                    text -> decoded.add(new Decoded(text, sourceMapFor(text, sourceMap), true)));
            decodeBase64(candidate, true).ifPresent(
                    text -> decoded.add(new Decoded(text, sourceMapFor(text, sourceMap), true)));
        }
    }

    private static int[] sourceMapFor(String text, int[] baseMap) {
        int[] sourceMap = new int[text.length() + 1];
        Arrays.fill(sourceMap, baseMap[0]);
        sourceMap[sourceMap.length - 1] = baseMap[baseMap.length - 1];
        return sourceMap;
    }

    private static Optional<String> decodeBase64(String value, boolean urlSafe) {
        try {
            byte[] bytes = (urlSafe ? Base64.getUrlDecoder() : Base64.getDecoder()).decode(value);
            return decodeUtf8(bytes);
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    private static Optional<Decoded> normalizeInvisible(String input) {
        MappedTextBuilder result = new MappedTextBuilder(input.length());
        boolean changed = false;
        for (int index = 0; index < input.length();) {
            int start = index;
            int codePoint = input.codePointAt(index);
            index += Character.charCount(codePoint);
            if (Character.getType(codePoint) == Character.FORMAT
                    || codePoint == 0x034F
                    || codePoint == 0xFEFF
                    || codePoint >= 0xFE00 && codePoint <= 0xFE0F
                    || codePoint >= 0xE0100 && codePoint <= 0xE01EF) {
                result.extendLastBoundary(index);
                changed = true;
            } else {
                result.appendPlain(input, start, index);
            }
        }
        return changed
                ? Optional.of(result.toDecoded())
                : Optional.empty();
    }

    private static Optional<String> decodeUtf8(byte[] bytes) {
        try {
            return Optional.of(StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString());
        } catch (CharacterCodingException exception) {
            return Optional.empty();
        }
    }

    private static int parseHex(String value, int start, int length) {
        int result = 0;
        for (int index = start; index < start + length; index++) {
            int digit = hexValue(value.charAt(index));
            if (digit < 0) {
                return -1;
            }
            result = (result << 4) | digit;
        }
        return result;
    }

    private static int hexValue(char value) {
        if (value >= '0' && value <= '9') {
            return value - '0';
        }
        if (value >= 'a' && value <= 'f') {
            return value - 'a' + 10;
        }
        if (value >= 'A' && value <= 'F') {
            return value - 'A' + 10;
        }
        return -1;
    }

    record Decoded(String text, int[] sourceMap, boolean wholeSpan) {
    }

    private static final class MappedTextBuilder {
        private final StringBuilder text;
        private int[] sourceMap;
        private int length;

        private MappedTextBuilder(int expectedLength) {
            text = new StringBuilder(expectedLength);
            sourceMap = new int[expectedLength + 1];
        }

        private void appendPlain(String input, int start, int end) {
            if (start >= end) {
                return;
            }
            if (length == 0) {
                sourceMap[0] = start;
            }
            ensureCapacity(length + end - start + 1);
            for (int index = start; index < end; index++) {
                text.append(input.charAt(index));
                sourceMap[++length] = index + 1;
            }
        }

        private void appendReplacement(String replacement, int start, int end) {
            if (replacement.isEmpty()) {
                extendLastBoundary(end);
                return;
            }
            if (length == 0) {
                sourceMap[0] = start;
            }
            ensureCapacity(length + replacement.length() + 1);
            for (int index = 0; index < replacement.length(); index++) {
                text.append(replacement.charAt(index));
                sourceMap[++length] = index == replacement.length() - 1 ? end : start;
            }
        }

        private void extendLastBoundary(int end) {
            sourceMap[length] = end;
        }

        private Decoded toDecoded() {
            return new Decoded(text.toString(), Arrays.copyOf(sourceMap, length + 1), false);
        }

        private void ensureCapacity(int required) {
            if (required > sourceMap.length) {
                sourceMap = Arrays.copyOf(sourceMap, Math.max(required, sourceMap.length * 2));
            }
        }
    }
}
