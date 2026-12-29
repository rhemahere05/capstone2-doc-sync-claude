package docsync.domain.redact;

import docsync.domain.SecretFinding;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

final class SecretPatterns {

    private static final List<PatternSpec> COMMON_PATTERNS = List.of(
            new PatternSpec(SecretFinding.Kind.AUTHORIZATION_HEADER,
                    "(?im)^\\s*Authorization\\s*:\\s*[^\\r\\n]+"),
            new PatternSpec(SecretFinding.Kind.COOKIE_HEADER,
                    "(?im)^\\s*Cookie\\s*:\\s*[^\\r\\n]+"),
            new PatternSpec(SecretFinding.Kind.BEARER_CREDENTIAL,
                    "(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]+=*"),
            new PatternSpec(SecretFinding.Kind.BASIC_CREDENTIAL,
                    "(?i)\\bBasic\\s+[A-Za-z0-9+/]+={0,2}"),
            new PatternSpec(SecretFinding.Kind.PRIVATE_KEY,
                    "-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----[\\s\\S]*?"
                            + "-----END (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----"),
            new PatternSpec(SecretFinding.Kind.TOKEN_ASSIGNMENT,
                    "(?i)\\b[A-Z0-9_.-]*(?:TOKEN|SECRET|PASSWORD|API[_-]?KEY|PAT)"
                            + "[A-Z0-9_.-]*\\s*[:=]\\s*[^\\s,;]+"));

    private SecretPatterns() {
    }

    static List<PatternSpec> forKnownToken(String knownToken) {
        List<PatternSpec> patterns = new ArrayList<>(COMMON_PATTERNS);
        if (knownToken != null && !knownToken.isBlank()) {
            patterns.add(new PatternSpec(SecretFinding.Kind.TOKEN, Pattern.quote(knownToken)));
        }
        return List.copyOf(patterns);
    }

    record PatternSpec(SecretFinding.Kind kind, Pattern pattern) {
        private PatternSpec(SecretFinding.Kind kind, String expression) {
            this(kind, Pattern.compile(expression));
        }
    }
}
