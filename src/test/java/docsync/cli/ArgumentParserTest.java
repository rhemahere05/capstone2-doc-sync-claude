package docsync.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.domain.MarkerPair;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ArgumentParserTest {

    private static final String[] BASE = {"--repo", "repo", "--issue", "DOCS-1"};

    @Test
    void defaultsToPreviewAndDefaultMarkers() {
        CliArguments parsed = ArgumentParser.parse(BASE);

        assertFalse(parsed.apply());
        assertTrue(parsed.target().isEmpty());
        assertEquals(Path.of("repo"), parsed.repositoryRoot());
        assertEquals(new MarkerPair("<!-- doc-sync:start -->", "<!-- doc-sync:end -->"),
                parsed.markers());
        assertEquals(CliArguments.JiraAdapter.MCP, parsed.jiraAdapter());
    }

    @Test
    void parsesApplyOnlyWhenTargetIsProvided() {
        CliArguments parsed = ArgumentParser.parse(
                "--repo", "repo", "--issue", "DOCS-1", "--target", "docs/issue.md", "--apply");

        assertTrue(parsed.apply());
        assertEquals(Optional.of(docsync.domain.RepoPath.of("docs/issue.md")), parsed.target());
    }

    @Test
    void parsesBothPerRunMarkersAndAdapter() {
        CliArguments parsed = ArgumentParser.parse(
                "--repo=repo", "--issue=DOCS-1", "--jira-adapter=rest",
                "--start-marker=<!-- custom:start -->", "--end-marker=<!-- custom:end -->");

        assertEquals(CliArguments.JiraAdapter.REST, parsed.jiraAdapter());
        assertEquals(new MarkerPair("<!-- custom:start -->", "<!-- custom:end -->"), parsed.markers());
    }

    @ParameterizedTest
    @MethodSource("invalidArgumentLists")
    void rejectsInvalidArgumentLists(String[] args) {
        assertThrows(IllegalArgumentException.class, () -> ArgumentParser.parse(args));
    }

    @Test
    void defaultsToPreviewWhenApplyIsNotSpecified() {
        CliArguments parsed = ArgumentParser.parse(BASE);
        assertFalse(parsed.apply());
    }

    private static Stream<Arguments> invalidArgumentLists() {
        return Stream.of(
                Arguments.of((Object) new String[] {"--repo", "repo", "--issue", "DOCS-1", "--other"}),
                Arguments.of((Object) new String[] {"--repo", "one", "--repo", "two", "--issue", "DOCS-1"}),
                Arguments.of((Object) new String[] {"--rep", "repo", "--issue", "DOCS-1"}),
                Arguments.of((Object) new String[] {"--repo", "--issue", "DOCS-1"}),
                Arguments.of((Object) new String[] {"--repo", "repo"}),
                Arguments.of((Object) new String[] {"--repo", "repo", "--issue", "DOCS-1", "--start-marker=x"}),
                Arguments.of((Object) new String[] {"--repo", "repo", "--issue", "DOCS-1", "--apply"}),
                Arguments.of((Object) new String[] {"--repo", "repo", "--issue", "DOCS-1", "--publish"}),
                Arguments.of((Object) new String[] {"--repo", "repo", "--issue", "DOCS-1", "--apply=true"}),
                Arguments.of((Object) new String[] {"--repo", "repo", "--issue", "DOCS-1", "--target="}),
                Arguments.of((Object) new String[] {
                        "--repo", "repo", "--issue", "DOCS-1",
                        "--start-marker=x", "--end-marker=x"
                }),
                Arguments.of((Object) new String[] {
                        "--repo", "repo", "--issue", "DOCS-1", "--jira-adapter", "soap"
                }));
    }
}
