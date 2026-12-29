package docsync.adapter.jira.mcp;

import docsync.domain.FailureKind;
import docsync.domain.JiraFetchResult;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class McpErrorClassifier {

    private static final Pattern STATUS_CODE = Pattern.compile("(?<![0-9])(401|403|404)(?![0-9])");

    public JiraFetchResult classify(String message) {
        String normalized = message == null ? "" : message.toLowerCase(Locale.ROOT);
        Matcher matcher = STATUS_CODE.matcher(normalized);
        if (matcher.find()) {
            int status = Integer.parseInt(matcher.group(1));
            if (status == 401) {
                return new JiraFetchResult.AuthFailed();
            }
            return new JiraFetchResult.NotFound(status);
        }
        if (normalized.contains("unauthorized") || normalized.contains("authentication failed")) {
            return new JiraFetchResult.AuthFailed();
        }
        if (normalized.contains("issue does not exist")
                || normalized.contains("issue not found")
                || normalized.contains("not found")) {
            return new JiraFetchResult.NotFound(0);
        }
        return new JiraFetchResult.TransportFailed(FailureKind.INVALID_RESPONSE, 1);
    }
}
