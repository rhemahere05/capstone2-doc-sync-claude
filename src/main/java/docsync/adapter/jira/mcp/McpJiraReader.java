package docsync.adapter.jira.mcp;

import docsync.domain.FailureKind;
import docsync.domain.IssueKey;
import docsync.domain.JiraFetchResult;
import docsync.domain.Violation;
import docsync.domain.security.OriginPolicy;
import docsync.port.JiraReadPort;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.spec.McpSchema;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import tools.jackson.databind.json.JsonMapper;

public final class McpJiraReader implements JiraReadPort {

    private final String jiraUrl;
    private final String token;
    private final Predicate<URI> originAllowed;
    private final LaunchSpecFactory launchSpecFactory;
    private final McpIssueMapper issueMapper;
    private final McpErrorClassifier errorClassifier;

    public McpJiraReader(Map<String, String> environment) {
        this(environment, McpJiraReader::defaultOriginAllowed, McpLaunchSpec::defaults);
    }

    McpJiraReader(
            Map<String, String> environment,
            Predicate<URI> originAllowed,
            LaunchSpecFactory launchSpecFactory) {
        Objects.requireNonNull(environment, "environment");
        this.jiraUrl = environment.get("JIRA_URL");
        this.token = environment.get("JIRA_PAT");
        this.originAllowed = Objects.requireNonNull(originAllowed, "originAllowed");
        this.launchSpecFactory = Objects.requireNonNull(launchSpecFactory, "launchSpecFactory");
        issueMapper = new McpIssueMapper();
        errorClassifier = new McpErrorClassifier();
    }

    @Override
    public JiraFetchResult fetch(IssueKey key) {
        Objects.requireNonNull(key, "key");
        URI origin;
        try {
            origin = parseOrigin(jiraUrl);
        } catch (IllegalArgumentException exception) {
            return new JiraFetchResult.ConfigurationFailed(Violation.Code.INVALID_ORIGIN);
        }
        if (!originAllowed.test(origin)) {
            return new JiraFetchResult.ConfigurationFailed(Violation.Code.INVALID_ORIGIN);
        }
        if (token == null || token.isBlank()) {
            return new JiraFetchResult.AuthFailed();
        }

        McpLaunchSpec launchSpec;
        try {
            launchSpec = launchSpecFactory.create(jiraUrl, token);
            verifyLaunchFiles(launchSpec);
        } catch (IOException | IllegalArgumentException exception) {
            return new JiraFetchResult.ConfigurationFailed(Violation.Code.INVALID_ARGUMENT);
        }

        StdioClientTransport transport = null;
        McpSyncClient client = null;
        try {
            McpJsonMapper jsonMapper = new JacksonMcpJsonMapper(JsonMapper.builder().build());
            ServerParameters parameters = ServerParameters.builder(
                            launchSpec.executable().toString())
                    .args(launchSpec.arguments())
                    .env(launchSpec.environment())
                    .build();
            parameters.getEnv().clear();
            parameters.getEnv().putAll(launchSpec.environment());
            transport = new ConfiguredStdioTransport(parameters, jsonMapper, launchSpec);
            transport.setStdErrorHandler(ignored -> { });
            client = McpClient.sync(transport)
                    .initializationTimeout(launchSpec.startupTimeout())
                    .requestTimeout(launchSpec.startupTimeout())
                    .build();
            McpSchema.InitializeResult initialization = client.initialize();
            if (initialization.serverInfo() == null
                    || !launchSpec.expectedServerVersion().equals(initialization.serverInfo().version())) {
                return new JiraFetchResult.ConfigurationFailed(Violation.Code.INVALID_ARGUMENT);
            }
            McpSchema.CallToolRequest call = McpSchema.CallToolRequest.builder()
                    .name(McpLaunchSpec.TOOL_NAME)
                    .arguments(Map.of(
                            "issue_key", key.value(),
                            "fields", List.of("summary", "status", "description", "issuetype",
                                    docsync.domain.JiraFieldCatalog.acceptanceCriteriaField()),
                            "comment_limit", 0,
                            "update_history", false))
                    .build();
            McpSchema.CallToolResult result = client.callTool(call);
            if (Boolean.TRUE.equals(result.isError())) {
                return errorClassifier.classify(textContent(result));
            }
            try {
                Object payload = result.structuredContent() == null
                        ? textContent(result) : result.structuredContent();
                return new JiraFetchResult.Found(issueMapper.map(key, payload));
            } catch (IllegalArgumentException exception) {
                return new JiraFetchResult.TransportFailed(FailureKind.INVALID_RESPONSE, 1);
            }
        } catch (RuntimeException exception) {
            return new JiraFetchResult.TransportFailed(
                    containsTimeout(exception) ? FailureKind.TIMEOUT : FailureKind.OTHER, 1);
        } finally {
            if (client != null) {
                if (!client.closeGracefully()) {
                    throw new IllegalStateException("MCP process did not stop gracefully");
                }
            } else if (transport != null) {
                transport.closeGracefully().block(launchSpec.startupTimeout());
            }
        }
    }

    @Override
    public void close() {
    }

    private static String textContent(McpSchema.CallToolResult result) {
        StringBuilder text = new StringBuilder();
        for (McpSchema.Content content : result.content()) {
            if (content instanceof McpSchema.TextContent textContent) {
                if (!text.isEmpty()) {
                    text.append('\n');
                }
                text.append(textContent.text());
            }
        }
        return text.toString();
    }

    private static URI parseOrigin(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Jira URL is missing");
        }
        URI uri = URI.create(value);
        String path = uri.getRawPath();
        if (uri.getScheme() == null || uri.getHost() == null
                || (path != null && !path.isEmpty() && !"/".equals(path))
                || uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("Jira URL is not an origin");
        }
        return uri;
    }

    private static boolean defaultOriginAllowed(URI candidate) {
        try {
            return OriginPolicy.loadDefault().allows(candidate);
        } catch (IOException exception) {
            return false;
        }
    }

    private static void verifyLaunchFiles(McpLaunchSpec spec) throws IOException {
        if (!Files.isRegularFile(spec.emptyEnvFile()) || Files.size(spec.emptyEnvFile()) != 0
                || !Files.isRegularFile(spec.requirementsLock())) {
            throw new IOException("MCP launch resource validation failed");
        }
    }

    private static boolean containsTimeout(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof TimeoutException
                    || current instanceof java.net.SocketTimeoutException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    @FunctionalInterface
    interface LaunchSpecFactory {
        McpLaunchSpec create(String jiraUrl, String token) throws IOException;
    }

    private static final class ConfiguredStdioTransport extends StdioClientTransport {

        private final McpLaunchSpec launchSpec;

        private ConfiguredStdioTransport(
                ServerParameters parameters, McpJsonMapper mapper, McpLaunchSpec launchSpec) {
            super(parameters, mapper, launchSpec.maximumMessageBytes());
            this.launchSpec = launchSpec;
        }

        @Override
        protected ProcessBuilder getProcessBuilder() {
            ProcessBuilder builder = super.getProcessBuilder();
            builder.directory(launchSpec.workingDirectory().toFile());
            builder.environment().clear();
            builder.environment().putAll(launchSpec.environment());
            return builder;
        }
    }
}
