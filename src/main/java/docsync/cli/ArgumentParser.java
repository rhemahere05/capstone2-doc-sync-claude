package docsync.cli;

import docsync.domain.IssueKey;
import docsync.domain.MarkerPair;
import docsync.domain.RepoPath;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class ArgumentParser {

    private static final String REPO = "--repo";
    private static final String ISSUE = "--issue";
    private static final String TARGET = "--target";
    private static final String APPLY = "--apply";
    private static final String ADAPTER = "--jira-adapter";
    private static final String START_MARKER = "--start-marker";
    private static final String END_MARKER = "--end-marker";
    private static final Set<String> VALUE_OPTIONS = Set.of(
            REPO, ISSUE, TARGET, ADAPTER, START_MARKER, END_MARKER);
    private static final MarkerPair DEFAULT_MARKERS =
            new MarkerPair("<!-- doc-sync:start -->", "<!-- doc-sync:end -->");

    private ArgumentParser() {
    }

    public static CliArguments parse(String... args) {
        if (args == null) {
            throw new IllegalArgumentException("Arguments are required");
        }

        Map<String, String> values = new HashMap<>();
        Set<String> seen = new HashSet<>();
        boolean apply = false;
        for (int index = 0; index < args.length; index++) {
            String argument = args[index];
            if (argument == null || !argument.startsWith("--")) {
                throw new IllegalArgumentException("Expected a long option");
            }

            int equals = argument.indexOf('=');
            String option = equals < 0 ? argument : argument.substring(0, equals);
            String inlineValue = equals < 0 ? null : argument.substring(equals + 1);
            if (APPLY.equals(option)) {
                if (inlineValue != null) {
                    throw new IllegalArgumentException("--apply does not take a value");
                }
                requireFirstOccurrence(seen, option);
                apply = true;
                continue;
            }
            if (!VALUE_OPTIONS.contains(option)) {
                throw new IllegalArgumentException("Unknown option");
            }
            requireFirstOccurrence(seen, option);

            String value = inlineValue;
            if (value == null) {
                if (index + 1 >= args.length || args[index + 1] == null
                        || args[index + 1].startsWith("--")) {
                    throw new IllegalArgumentException("Option value is missing");
                }
                value = args[++index];
            }
            if (value.isBlank()) {
                throw new IllegalArgumentException("Option value is missing");
            }
            values.put(option, value);
        }

        String repository = required(values, REPO);
        Path repositoryRoot;
        try {
            repositoryRoot = Path.of(repository);
        } catch (InvalidPathException exception) {
            throw new IllegalArgumentException("Repository path is invalid");
        }

        String issueValue = required(values, ISSUE);
        if (issueValue.indexOf(',') >= 0) {
            throw new IllegalArgumentException("Only one issue may be specified");
        }
        IssueKey issueKey = IssueKey.of(issueValue);
        Optional<RepoPath> target = parseTarget(values.get(TARGET), repositoryRoot);
        CliArguments.JiraAdapter jiraAdapter = parseAdapter(values.get(ADAPTER));
        boolean hasStart = values.containsKey(START_MARKER);
        boolean hasEnd = values.containsKey(END_MARKER);
        if (hasStart != hasEnd) {
            throw new IllegalArgumentException("Both marker options must be supplied together");
        }
        MarkerPair markers = hasStart
                ? new MarkerPair(values.get(START_MARKER), values.get(END_MARKER))
                : DEFAULT_MARKERS;
        return new CliArguments(repositoryRoot, issueKey, target, apply, jiraAdapter, markers);
    }

    private static void requireFirstOccurrence(Set<String> seen, String option) {
        if (!seen.add(option)) {
            throw new IllegalArgumentException("Option was repeated");
        }
    }

    private static String required(Map<String, String> values, String option) {
        String value = values.get(option);
        if (value == null) {
            throw new IllegalArgumentException("Required option is missing");
        }
        return value;
    }

    private static CliArguments.JiraAdapter parseAdapter(String value) {
        if (value == null || "mcp".equals(value)) {
            return CliArguments.JiraAdapter.MCP;
        }
        if ("rest".equals(value)) {
            return CliArguments.JiraAdapter.REST;
        }
        throw new IllegalArgumentException("Jira adapter is invalid");
    }

    private static Optional<RepoPath> parseTarget(String value, Path repositoryRoot) {
        if (value == null) {
            return Optional.empty();
        }
        if (value.indexOf(',') >= 0 || containsWildcard(value)
                || value.endsWith("/") || value.endsWith("\\")) {
            throw new IllegalArgumentException("Only one file target may be specified");
        }
        RepoPath target = RepoPath.of(value);
        Path resolved = repositoryRoot.toAbsolutePath().normalize()
                .resolve(target.value()).normalize();
        try {
            if (Files.isDirectory(resolved)) {
                throw new IllegalArgumentException("Target must be a file, not a directory");
            }
        } catch (SecurityException exception) {
            throw new IllegalArgumentException("Target cannot be inspected");
        }
        return Optional.of(target);
    }

    private static boolean containsWildcard(String value) {
        return value.chars().anyMatch(character ->
                character == '*' || character == '?' || character == '['
                        || character == ']' || character == '{' || character == '}');
    }
}
