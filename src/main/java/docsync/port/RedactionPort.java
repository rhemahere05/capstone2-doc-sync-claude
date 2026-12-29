package docsync.port;

import docsync.domain.RedactedText;
import docsync.domain.SecretFinding;
import java.util.List;

public interface RedactionPort {
    List<SecretFinding> scan(String text);

    RedactedText redact(String text);
}
