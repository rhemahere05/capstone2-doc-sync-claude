package docsync.domain.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OriginPolicyTest {

    private final OriginPolicy policy = new OriginPolicy(List.of(
            URI.create("https://jira.example.test"),
            URI.create("https://localhost:9443")));

    @ParameterizedTest
    @CsvSource({
            "https://jira.example.test, true",
            "https://JIRA.EXAMPLE.TEST, true",
            "https://jira.example.test:443/rest/api/2, false",
            "https://localhost:9443, true",
            "https://jira.example.test., false",
            "https://jira.example.test.attacker.invalid, false",
            "https://jira.example.test:8443, false",
            "http://jira.example.test, false",
            "https://user@jira.example.test, false",
            "https://192.0.2.17, false",
            "https://0x7f000001, false",
            "https://[2001:db8::17], false"
    })
    void checksExactHttpsOrigins(String value, boolean expected) {
        assertEquals(expected, policy.allows(value));
    }

    @Test
    void defaultAllowlistDoesNotTrustAnUnconfiguredOrigin() throws Exception {
        assertFalse(OriginPolicy.loadDefault().allows("https://jira.example.test"));
    }
}
