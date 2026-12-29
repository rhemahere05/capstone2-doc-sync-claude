package docsync.domain.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AcceptanceCriteriaSplitterTest {

    private final AcceptanceCriteriaSplitter splitter = new AcceptanceCriteriaSplitter();

    @Test
    void leavesDescriptionUnchangedWhenNoCriteriaHeadingExists() {
        var result = splitter.split("Description\n\n");

        assertEquals("Description", result.description());
        assertEquals(java.util.Optional.empty(), result.acceptanceCriteria());
    }

    @Test
    void trimsOnlyTrailingBlankLinesAndPreservesTrailingSpaces() {
        var result = splitter.split("Description  \n\n### Acceptance criteria\nCheck  \n\n");

        assertEquals("Description  ", result.description());
        assertEquals(java.util.Optional.of("Check  "), result.acceptanceCriteria());
    }
}
