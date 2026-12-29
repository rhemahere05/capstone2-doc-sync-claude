package docsync.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docsync.domain.security.StartupSetting;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class StartupGuardTest {

    @Test
    void detectsEachForbiddenSystemPropertyWithoutReturningItsValue() {
        for (StartupSetting setting : StartupSetting.values()) {
            Optional<StartupSetting> refusal = StartupGuard.findRefusal(
                    Map.of(setting.propertyName(), "SYNTHETIC-CANARY"), Map.of());
            assertEquals(Optional.of(setting), refusal);
        }
    }

    @Test
    void detectsEachForbiddenPropertyInBothJvmOptionVariables() {
        for (String variable : new String[] {"JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS"}) {
            for (StartupSetting setting : StartupSetting.values()) {
                String options = "-Dunrelated.option=true -D" + setting.propertyName()
                        + "=SYNTHETIC-CANARY";
                assertEquals(Optional.of(setting), StartupGuard.findRefusal(
                        Map.of(), Map.of(variable, options)));
            }
        }
    }

    @Test
    void doesNotMatchAPropertyWithASimilarName() {
        assertTrue(StartupGuard.findRefusal(Map.of(), Map.of(
                "JAVA_TOOL_OPTIONS", "-Djdk.httpclient.HttpClient.logging=true")).isEmpty());
    }

    @Test
    void allowsAProcessWithoutForbiddenSettings() {
        assertFalse(StartupGuard.findRefusal(Map.of(), Map.of()).isPresent());
    }
}
