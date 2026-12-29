package docsync.cli;

import docsync.domain.security.StartupSetting;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

public final class StartupGuard {

    private static final String[] JVM_OPTION_ENVIRONMENT = {
            "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS"
    };

    private StartupGuard() {
    }

    static Optional<StartupSetting> findRefusal(
            Map<String, String> systemProperties,
            Map<String, String> environment) {
        for (StartupSetting setting : StartupSetting.values()) {
            if (systemProperties.containsKey(setting.propertyName())) {
                return Optional.of(setting);
            }
        }
        for (String variable : JVM_OPTION_ENVIRONMENT) {
            String options = environment.get(variable);
            if (options == null) {
                continue;
            }
            for (StartupSetting setting : StartupSetting.values()) {
                if (hasPropertyOption(options, setting)) {
                    return Optional.of(setting);
                }
            }
        }
        return Optional.empty();
    }

    static void installUncaughtExceptionHandler() {
        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> System.exit(70));
    }

    private static boolean hasPropertyOption(String options, StartupSetting setting) {
        String pattern = "(?<![A-Za-z0-9_.-])-D" + Pattern.quote(setting.propertyName())
                + "(?=$|[\\s=\\\"'])";
        return Pattern.compile(pattern).matcher(options).find();
    }
}
