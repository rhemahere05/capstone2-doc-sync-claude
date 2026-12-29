package docsync.domain.security;

import docsync.domain.JiraFieldCatalog;
import java.net.URI;
import java.util.regex.Pattern;

public final class EndpointPolicy {

    private static final String MYSELF_PATH = "/rest/api/2/myself";
    private static final Pattern ISSUE_PATH =
            Pattern.compile("/rest/api/2/issue/[A-Z][A-Z0-9_]+-[0-9]+");

    private EndpointPolicy() {
    }

    public static boolean allows(String method, URI endpoint) {
        if (!"GET".equals(method) || endpoint == null || endpoint.getRawFragment() != null
                || endpoint.getRawUserInfo() != null) {
            return false;
        }

        String rawPath = endpoint.getRawPath();
        if (rawPath == null || !rawPath.equals(endpoint.getPath())) {
            return false;
        }
        if (MYSELF_PATH.equals(rawPath)) {
            return endpoint.getRawQuery() == null;
        }
        return ISSUE_PATH.matcher(rawPath).matches()
                && ("fields=summary,status,description,issuetype,"
                + JiraFieldCatalog.acceptanceCriteriaField()).equals(endpoint.getRawQuery());
    }
}
