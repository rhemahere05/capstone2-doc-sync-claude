package docsync.adapter.jira.mcp;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public record McpLaunchSpec(
        Path executable,
        List<String> arguments,
        Map<String, String> environment,
        Path workingDirectory,
        Path emptyEnvFile,
        Path requirementsLock,
        String expectedServerVersion,
        int maximumMessageBytes,
        java.time.Duration startupTimeout) {

    public static final String SERVER_VERSION = "0.25.2";
    public static final String TOOL_NAME = "jira_get_issue";
    public static final int MAXIMUM_MESSAGE_BYTES = 1024 * 1024;
    public static final java.time.Duration STARTUP_TIMEOUT = java.time.Duration.ofSeconds(120);

    private static final Set<String> APPLICATION_ENVIRONMENT_NAMES = Set.of(
            "JIRA_URL",
            "JIRA_PERSONAL_TOKEN",
            "ATLASSIAN_RETRY_TOTAL",
            "JIRA_TIMEOUT",
            "ATLASSIAN_MAX_RESPONSE_BYTES",
            "ENABLED_TOOLS",
            "READ_ONLY_MODE");
    private static final Set<String> OS_ENVIRONMENT_NAMES = Set.of(
            "APPDATA",
            "HOMEDRIVE",
            "HOMEPATH",
            "LOCALAPPDATA",
            "PATH",
            "PROCESSOR_ARCHITECTURE",
            "SYSTEMDRIVE",
            "SYSTEMROOT",
            "TEMP",
            "USERNAME",
            "USERPROFILE");

    public McpLaunchSpec {
        executable = requireAbsolute(executable, "executable");
        arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
        workingDirectory = requireAbsolute(workingDirectory, "workingDirectory");
        emptyEnvFile = requireAbsolute(emptyEnvFile, "emptyEnvFile");
        requirementsLock = requireAbsolute(requirementsLock, "requirementsLock");
        Objects.requireNonNull(expectedServerVersion, "expectedServerVersion");
        Objects.requireNonNull(startupTimeout, "startupTimeout");
        if (startupTimeout.isZero() || startupTimeout.isNegative()
                || startupTimeout.compareTo(STARTUP_TIMEOUT) > 0) {
            throw new IllegalArgumentException("MCP startup timeout is invalid");
        }
        Set<String> extraEnvironmentNames = new java.util.HashSet<>(environment.keySet());
        extraEnvironmentNames.removeAll(APPLICATION_ENVIRONMENT_NAMES);
        if (!environment.keySet().containsAll(APPLICATION_ENVIRONMENT_NAMES)
                || !OS_ENVIRONMENT_NAMES.containsAll(extraEnvironmentNames)) {
            throw new IllegalArgumentException("MCP child environment is not restricted");
        }
        if (!SERVER_VERSION.equals(expectedServerVersion)
                || maximumMessageBytes != MAXIMUM_MESSAGE_BYTES) {
            throw new IllegalArgumentException("MCP launch limits do not match the pinned server");
        }
        if (arguments.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("MCP launch arguments contain a null value");
        }
        String childToken = environment.get("JIRA_PERSONAL_TOKEN");
        for (String argument : arguments) {
            if (argument.equals(childToken)) {
                throw new IllegalArgumentException("Jira token must not appear in MCP arguments");
            }
        }
        if (!arguments.contains("--read-only") || !arguments.contains("--env-file")
                || !arguments.contains("mcp-atlassian")) {
            throw new IllegalArgumentException("MCP launch is missing required restrictions");
        }
    }

    public static McpLaunchSpec defaults(String jiraUrl, String token) throws IOException {
        Path installRoot = installationRoot();
        Path lock = installRoot.resolve("dist").resolve("mcp-requirements.lock");
        Path envFile = installRoot.resolve("dist").resolve("empty.env");
        Path workingDirectory = Path.of(System.getProperty("java.home")).toRealPath();
        Path executable = resolveExecutable("uvx", System.getenv("PATH"));
        if (!Files.isRegularFile(lock) || !containsPinnedPackage(lock)
                || !Files.isRegularFile(envFile) || Files.size(envFile) != 0) {
            throw new IOException("MCP installation resources are missing or invalid");
        }
        Map<String, String> childEnvironment = childEnvironment(jiraUrl, token, System.getenv());
        List<String> arguments = List.of(
                "--offline",
                "--with-requirements", lock.toString(),
                "mcp-atlassian",
                "--read-only",
                "--env-file", envFile.toString());
        return new McpLaunchSpec(executable, arguments, childEnvironment,
                workingDirectory, envFile, lock, SERVER_VERSION,
                MAXIMUM_MESSAGE_BYTES, STARTUP_TIMEOUT);
    }

    static Map<String, String> childEnvironment(
            String jiraUrl, String token, Map<String, String> hostEnvironment) {
        Map<String, String> childEnvironment = new HashMap<>();
        for (String name : OS_ENVIRONMENT_NAMES) {
            String value = hostEnvironment.get(name);
            if (value != null && !value.isBlank()) {
                childEnvironment.put(name, value);
            }
        }
        childEnvironment.put("JIRA_URL", jiraUrl);
        childEnvironment.put("JIRA_PERSONAL_TOKEN", token);
        childEnvironment.put("ATLASSIAN_RETRY_TOTAL", "0");
        childEnvironment.put("JIRA_TIMEOUT", "30");
        childEnvironment.put("ATLASSIAN_MAX_RESPONSE_BYTES", Integer.toString(MAXIMUM_MESSAGE_BYTES));
        childEnvironment.put("ENABLED_TOOLS", TOOL_NAME);
        childEnvironment.put("READ_ONLY_MODE", "true");
        return Map.copyOf(childEnvironment);
    }

    private static Path resolveExecutable(String command, String pathValue) throws IOException {
        if (pathValue == null || pathValue.isBlank()) {
            throw new IOException("uvx is not available on PATH");
        }
        String executableName = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT)
                .contains("win") ? command + ".exe" : command;
        for (String entry : pathValue.split(java.io.File.pathSeparator)) {
            Path candidate = Path.of(entry).resolve(executableName).toAbsolutePath().normalize();
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new IOException("uvx is not available on PATH");
    }

    private static Path installationRoot() throws IOException {
        try {
            Path codeLocation = Path.of(McpLaunchSpec.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
            return Files.isDirectory(codeLocation) ? codeLocation : codeLocation.getParent();
        } catch (java.net.URISyntaxException | NullPointerException exception) {
            throw new IOException("MCP installation location is unavailable", exception);
        }
    }

    private static boolean containsPinnedPackage(Path lock) throws IOException {
        String content = Files.readString(lock, StandardCharsets.UTF_8);
        return content.contains("mcp-atlassian==" + SERVER_VERSION)
                && content.lines().anyMatch(line -> line.matches("\\s*--hash=sha256:[0-9a-f]{64}"));
    }

    private static Path requireAbsolute(Path path, String name) {
        Objects.requireNonNull(path, name);
        Path normalized = path.toAbsolutePath().normalize();
        if (!normalized.isAbsolute()) {
            throw new IllegalArgumentException(name + " must be absolute");
        }
        return normalized;
    }
}
