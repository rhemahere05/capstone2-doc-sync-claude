package docsync.adapter.console;

import docsync.domain.security.StartupSetting;
import java.util.Objects;

public final class ConsoleReporter {

    private ConsoleReporter() {
    }

    public static void reportStartupRefusal(StartupSetting setting) {
        Objects.requireNonNull(setting, "setting");
        System.err.println("Refusing to start: " + setting.propertyName() + " is enabled.");
    }
}
