package docsync.adapter.jira.rest;

import docsync.domain.IssueKey;
import docsync.domain.JiraFieldCatalog;
import docsync.domain.issue.JiraIssue;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

public final class RestIssueMapper {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public JiraIssue map(IssueKey requestedKey, byte[] json) {
        Objects.requireNonNull(requestedKey, "requestedKey");
        Objects.requireNonNull(json, "json");
        Map<?, ?> issue;
        try {
            issue = asMap(JSON.readValue(json, Object.class), "issue");
        } catch (JacksonException exception) {
            throw new IllegalArgumentException("Jira issue response is not valid JSON", exception);
        }

        String key = requiredString(issue.get("key"), "key");
        if (!requestedKey.value().equals(key)) {
            throw new IllegalArgumentException("Jira returned a different issue key");
        }
        Map<?, ?> fields = asMap(issue.get("fields"), "fields");
        String summary = nullableString(fields.get("summary"), "summary");
        String status = nullableString(namedValue(fields.get("status"), "status"), "status");
        String description = nullableString(fields.get("description"), "description");
        Optional<String> issueType = optionalString(
                namedValue(fields.get("issuetype"), "issuetype"), "issuetype");
        Optional<String> acceptanceCriteria = optionalString(
                valueOf(fields.get(JiraFieldCatalog.acceptanceCriteriaField())),
                JiraFieldCatalog.acceptanceCriteriaField());
        return new JiraIssue(requestedKey, summary, status, description, issueType, acceptanceCriteria);
    }

    static String requestedFields() {
        return "summary,status,description,issuetype," + JiraFieldCatalog.acceptanceCriteriaField();
    }

    private static Object namedValue(Object value, String field) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            return map.get("name");
        }
        throw new IllegalArgumentException("Jira " + field + " field has an invalid shape");
    }

    private static Object valueOf(Object value) {
        if (value instanceof Map<?, ?> map && map.containsKey("value")) {
            return map.get("value");
        }
        return value;
    }

    private static Map<?, ?> asMap(Object value, String field) {
        if (value instanceof Map<?, ?> map) {
            return map;
        }
        throw new IllegalArgumentException("Jira " + field + " field has an invalid shape");
    }

    private static String requiredString(Object value, String field) {
        return nullableString(value, field);
    }

    private static String nullableString(Object value, String field) {
        if (value == null) {
            return "";
        }
        if (value instanceof String text) {
            return text;
        }
        throw new IllegalArgumentException("Jira " + field + " field has an invalid shape");
    }

    private static Optional<String> optionalString(Object value, String field) {
        if (value == null) {
            return Optional.empty();
        }
        return Optional.of(nullableString(value, field));
    }
}
