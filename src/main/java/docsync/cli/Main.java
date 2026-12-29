package docsync.cli;

import docsync.adapter.fs.FileSystemRepository;
import docsync.adapter.fs.AtomicFileWriter;
import docsync.adapter.console.ConsoleReporter;
import docsync.adapter.jira.mcp.McpJiraReader;
import docsync.adapter.jira.rest.RestJiraReader;
import docsync.application.SyncService;
import docsync.domain.SyncOutcome;
import docsync.domain.SyncRequest;
import docsync.domain.redact.LayeredRedactor;
import docsync.domain.security.StartupSetting;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.function.Function;

public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        StartupGuard.installUncaughtExceptionHandler();
        int exitCode = run(args);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    public static int run(String... args) {
        Map<String, String> environment = System.getenv();
        return run(args, systemProperties(), environment,
                arguments -> defaultService(arguments, environment));
    }

    static int run(String[] args, Map<String, String> properties, Map<String, String> environment) {
        return run(args, properties, environment,
                arguments -> defaultService(arguments, environment));
    }

    static int run(
            String[] args,
            Map<String, String> properties,
            Map<String, String> environment,
            Function<CliArguments, SyncService> serviceFactory) {
        return run(args, properties, environment, serviceFactory, new AttendedCheck());
    }

    static int run(
            String[] args,
            Map<String, String> properties,
            Map<String, String> environment,
            Function<CliArguments, SyncService> serviceFactory,
            AttendedCheck attendedCheck) {
        Optional<StartupSetting> refusal = StartupGuard.findRefusal(properties, environment);
        if (refusal.isPresent()) {
            ConsoleReporter.reportStartupRefusal(refusal.get());
            return 2;
        }
        try {
            CliArguments arguments = ArgumentParser.parse(args);
            if (arguments.apply() && !attendedCheck.hasInteractiveConsole()) {
                return 2;
            }
            try (SyncService service = serviceFactory.apply(arguments)) {
                SyncOutcome outcome = service.run(new SyncRequest(
                        arguments.repositoryRoot(),
                        arguments.issueKey(),
                        arguments.target(),
                        arguments.markers(),
                        arguments.apply()));
                new ConsoleReporter().report(outcome);
                return outcome.exitCode();
            }
        } catch (IllegalArgumentException exception) {
            return 2;
        }
    }

    private static SyncService defaultService(
            CliArguments arguments, Map<String, String> environment) {
        var jiraReader = arguments.jiraAdapter() == CliArguments.JiraAdapter.REST
                ? new RestJiraReader(environment)
                : new McpJiraReader(environment);
        return new SyncService(
                new FileSystemRepository(arguments.repositoryRoot()), jiraReader,
                new LayeredRedactor(environment.get("JIRA_PAT")),
                arguments.apply() ? new AtomicFileWriter(arguments.repositoryRoot()) : null);
    }

    private static Map<String, String> systemProperties() {
        Properties properties = System.getProperties();
        Map<String, String> values = new HashMap<>();
        for (String name : properties.stringPropertyNames()) {
            values.put(name, properties.getProperty(name));
        }
        return values;
    }
}
