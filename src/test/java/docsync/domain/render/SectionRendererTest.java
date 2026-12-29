package docsync.domain.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.domain.IssueKey;
import docsync.domain.MarkerPair;
import docsync.domain.issue.JiraIssue;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SectionRendererTest {

    private static final MarkerPair MARKERS =
            new MarkerPair("<!-- doc-sync:start -->", "<!-- doc-sync:end -->");
    private final SectionRenderer renderer = new SectionRenderer();

    @Test
    void rendersDeterministicSectionAndEscapesSummary() {
        JiraIssue issue = issue(
                "Refresh <title>\ncontinued", "In Progress", "First line\r\nSecond line\n\n",
                Optional.of("Story"), Optional.of("Criteria"));

        assertEquals("## DOCS-12: Refresh &lt;title> continued\n\n"
                + "- **Status:** In Progress\n"
                + "- **Issue type:** Story\n\n"
                + "### Description\n\n"
                + "```\nFirst line\nSecond line\n```\n\n"
                + "### Acceptance criteria\n\n"
                + "```\nCriteria\n```",
                renderer.render(issue, MARKERS));
    }

    @Test
    void usesLongerFencesThanAnyFenceInJiraText() {
        JiraIssue issue = issue("Summary", "Open", "Text with ```` inside",
                Optional.empty(), Optional.empty());

        String rendered = renderer.render(issue, MARKERS);

        assertTrue(rendered.contains("`````\\nText with ```` inside\\n`````".replace("\\n", "\n")));
        assertTrue(rendered.contains("### Acceptance criteria\n\nNot provided in Jira."));
    }

    @Test
    void usesDescriptionCriteriaAsFallbackAndMovesItOutOfDescription() {
        JiraIssue issue = issue("Summary", "Open",
                "Intro\n\n  8. **Acceptance criteria:**\n- First check\n- Second check\n\n"
                        + "  9. Follow-up\nText after the next same-style heading",
                Optional.empty(), Optional.empty());

        String rendered = renderer.render(issue, MARKERS);

        assertTrue(rendered.contains("```\nIntro\n```"));
        assertTrue(rendered.contains("```\n- First check\n- Second check\n```"));
        assertTrue(!rendered.contains("8. **Acceptance criteria:**"));
        assertTrue(!rendered.contains("9. Follow-up"));
    }

    @Test
    void wikiHeadingAndFollowingHeadingUseTheSamePrefixStyle() {
        JiraIssue issue = issue("Summary", "Open",
                "Before\nh2. Acceptance criteria\nAccepted\nh2. Follow-up\nLater",
                Optional.empty(), Optional.empty());

        String rendered = renderer.render(issue, MARKERS);

        assertTrue(rendered.contains("```\nBefore\n```"));
        assertTrue(rendered.contains("```\nAccepted\n```"));
        assertTrue(!rendered.contains("h2. Follow-up"));
    }

    @Test
    void rejectsDuplicateCriteriaAndMissingRequiredFields() {
        JiraIssue duplicate = issue("Summary", "Open",
                "### Acceptance criteria\nOne\n### Acceptance Criteria\nTwo",
                Optional.empty(), Optional.empty());
        JiraIssue missingSummary = issue(" ", "Open", "Description",
                Optional.empty(), Optional.empty());

        assertThrows(IssueRenderException.class, () -> renderer.render(duplicate, MARKERS));
        assertTrue(assertThrows(IssueRenderException.class,
                () -> renderer.render(missingSummary, MARKERS)).getMessage().contains("summary"));
    }

    @Test
    void rejectsMarkerLinesFromAnyJiraField() {
        JiraIssue issue = issue("Summary", "Open",
                "Description\n<!-- doc-sync:end -->", Optional.empty(), Optional.empty());

        assertThrows(IssueRenderException.class, () -> renderer.render(issue, MARKERS));
    }

    @Test
    void providedCriteriaFieldTakesPrecedenceWithoutChangingDescription() {
        JiraIssue issue = issue("Summary", "Open",
                "Description\n### Acceptance criteria\nOriginal criteria",
                Optional.empty(), Optional.of("Field criteria"));

        String rendered = renderer.render(issue, MARKERS);

        assertTrue(rendered.contains("Description\n### Acceptance criteria\nOriginal criteria"));
        assertTrue(rendered.contains("```\nField criteria\n```"));
    }

    private static JiraIssue issue(
            String summary,
            String status,
            String description,
            Optional<String> issueType,
            Optional<String> acceptanceCriteria) {
        return new JiraIssue(IssueKey.of("DOCS-12"), summary, status, description,
                issueType, acceptanceCriteria);
    }
}
