package docsync.domain;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public final class JiraFieldCatalog {

    private static final String ACCEPTANCE_CRITERIA_RESOURCE =
            "/jira-acceptance-criteria-field.txt";

    private JiraFieldCatalog() {
    }

    public static String acceptanceCriteriaField() {
        try (InputStream input = JiraFieldCatalog.class.getResourceAsStream(
                ACCEPTANCE_CRITERIA_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("Jira field resource is missing");
            }
            String field = new String(input.readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!field.matches("customfield_[0-9]+")) {
                throw new IllegalStateException("Jira field resource is invalid");
            }
            return field;
        } catch (IOException exception) {
            throw new IllegalStateException("Jira field resource could not be read", exception);
        }
    }
}
