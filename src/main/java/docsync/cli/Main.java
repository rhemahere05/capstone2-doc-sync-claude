package docsync.cli;

import docsync.adapter.console.ConsoleReporter;
import docsync.domain.security.StartupSetting;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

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
        return run(args, systemProperties(), System.getenv());
    }

    static int run(String[] args, Map<String, String> properties, Map<String, String> environment) {
        Optional<StartupSetting> refusal = StartupGuard.findRefusal(properties, environment);
        if (refusal.isPresent()) {
            ConsoleReporter.reportStartupRefusal(refusal.get());
            return 2;
        }
        try {
            ArgumentParser.parse(args);
            return 0;
        } catch (IllegalArgumentException exception) {
            return 2;
        }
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
