package docsync.cli;

import java.util.Objects;
import java.util.function.BooleanSupplier;

final class AttendedCheck {

    private final BooleanSupplier consoleProbe;

    AttendedCheck() {
        this(() -> System.console() != null);
    }

    AttendedCheck(BooleanSupplier consoleProbe) {
        this.consoleProbe = Objects.requireNonNull(consoleProbe, "consoleProbe");
    }

    boolean hasInteractiveConsole() {
        return consoleProbe.getAsBoolean();
    }
}
