package docsync.adapter.jira.mcp;

import docsync.domain.IssueKey;
import docsync.domain.JiraFieldCatalog;
import docsync.domain.issue.JiraIssue;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

public final class McpIssueMapper {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public JiraIssue map(IssueKey requestedKey, Object response) {
        Objects.requireNonNull(requestedKey, "requestedKey");
        Object parsed = response;
        if (response instanceof String text) {
            try {
                parsed = JSON.readValue(text, Object.class);
            } catch (JacksonException exception) {
                throw new IllegalArgumentException("MCP issue response is not valid JSON", exception);
            }
        }
        Map<?, ?> issue = asMap(parsed, "issue");
        if (issue.get("issue") instanceof Map<?, ?> nestedIssue) {
            issue = nestedIssue;
        }
        String returnedKey = string(issue.get("key"), "key");
        if (!requestedKey.value().equals(returnedKey)) {
            throw new IllegalArgumentException("MCP returned a different issue key");
        }
        Map<?, ?> fields = issue.get("fields") instanceof Map<?, ?> map ? map : issue;
        String summary = nullableText(fields.get("summary"), "summary");
        String status = nullableText(namedValue(fields.get("status"), "status"), "status");
        String description = nullableText(fields.get("description"), "description");
        Optional<String> issueType = optionalText(
                namedValue(fields.get("issuetype"), "issuetype"), "issuetype");
        Object criteria = fields.get(JiraFieldCatalog.acceptanceCriteriaField());
        if (criteria instanceof Map<?, ?> map && map.containsKey("value")) {
            criteria = map.get("value");
        }
        Optional<String> acceptanceCriteria = optionalText(criteria,
                JiraFieldCatalog.acceptanceCriteriaField());
        return new JiraIssue(requestedKey, summary, status, description, issueType, acceptanceCriteria);
    }

    private static Map<?, ?> asMap(Object value, String field) {
        if (value instanceof Map<?, ?> map) {
            return map;
        }
        throw new IllegalArgumentException("MCP " + field + " field has an invalid shape");
    }

    private static Object namedValue(Object value, String field) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            return map.get("name");
        }
        throw new IllegalArgumentException("MCP " + field + " field has an invalid shape");
    }

    private static String string(Object value, String field) {
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        throw new IllegalArgumentException("MCP " + field + " field is missing");
    }

    private static String nullableText(Object value, String field) {
        if (value == null) {
            return "";
        }
        if (value instanceof String text) {
            return text;
        }
        throw new IllegalArgumentException("MCP " + field + " field has an invalid shape");
    }

    private static Optional<String> optionalText(Object value, String field) {
        if (value == null) {
            return Optional.empty();
        }
        return Optional.of(nullableText(value, field));
    }
}
