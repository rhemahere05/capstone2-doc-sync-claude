package docsync.cli;

import docsync.adapter.fs.FileSystemRepository;
import docsync.adapter.console.ConsoleReporter;
import docsync.application.SyncService;
import docsync.domain.FailureKind;
import docsync.domain.JiraFetchResult;
import docsync.domain.SyncOutcome;
import docsync.domain.SyncRequest;
import docsync.domain.redact.LayeredRedactor;
import docsync.domain.security.StartupSetting;
import docsync.port.JiraReadPort;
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
        return run(args, systemProperties(), System.getenv(), Main::defaultService);
    }

    static int run(String[] args, Map<String, String> properties, Map<String, String> environment) {
        return run(args, properties, environment, Main::defaultService);
    }

    static int run(
            String[] args,
            Map<String, String> properties,
            Map<String, String> environment,
            Function<CliArguments, SyncService> serviceFactory) {
        Optional<StartupSetting> refusal = StartupGuard.findRefusal(properties, environment);
        if (refusal.isPresent()) {
            ConsoleReporter.reportStartupRefusal(refusal.get());
            return 2;
        }
        try {
            CliArguments arguments = ArgumentParser.parse(args);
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

    private static SyncService defaultService(CliArguments arguments) {
        JiraReadPort unavailableReader = new JiraReadPort() {
            @Override
            public JiraFetchResult fetch(docsync.domain.IssueKey key) {
                return new JiraFetchResult.TransportFailed(FailureKind.OTHER, 1);
            }

            @Override
            public void close() {
            }
        };
        return new SyncService(
                new FileSystemRepository(arguments.repositoryRoot()),
                unavailableReader,
                new LayeredRedactor());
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
