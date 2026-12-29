package docsync.domain.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class EndpointPolicyTest {

    @ParameterizedTest
    @CsvSource({
            "GET, https://jira.example.test/rest/api/2/myself, true",
            "GET, 'https://jira.example.test/rest/api/2/issue/DOCS-1?fields=summary,status,description,issuetype,customfield_12700', true",
            "POST, https://jira.example.test/rest/api/2/myself, false",
            "GET, 'https://jira.example.test/rest/api/2/issue/docs-1?fields=summary,status,description,issuetype,customfield_12700', false",
            "GET, 'https://jira.example.test/rest/api/2/issue/DOCS-1?fields=summary,status,description,issuetype,customfield_12700&expand=names', false",
            "GET, 'https://jira.example.test/rest/api/2/issue/DOCS%2D1?fields=summary,status,description,issuetype,customfield_12700', false",
            "GET, https://jira.example.test/rest/api/2/myself?expand=groups, false",
            "GET, https://jira.example.test/rest/api/2/issue/DOCS-1/, false"
    })
    void allowsOnlyTheFixedGetEndpoints(String method, String value, boolean expected) {
        assertEquals(expected, EndpointPolicy.allows(method, URI.create(value)));
    }
}
