package docsync.adapter.jira.mcp;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.json.JsonMapper;

public final class McpStdioStub {

    private static final Set<String> EXPECTED_ENVIRONMENT =
            McpLaunchSpec.childEnvironment("https://jira.invalid", "synthetic", System.getenv())
                    .keySet();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private McpStdioStub() {
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length == 0 ? "found" : args[0];
        boolean validEnvironment = System.getenv().keySet().equals(EXPECTED_ENVIRONMENT);
        boolean validArguments = contains(args, "--read-only")
                && contains(args, "--env-file") && contains(args, "mcp-atlassian")
                && emptyEnvFile(args);
        try (BufferedReader input = new BufferedReader(
                new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = input.readLine()) != null) {
                Map<?, ?> request = JSON.readValue(line, Map.class);
                Object id = request.get("id");
                String method = (String) request.get("method");
                if (id == null) {
                    continue;
                }
                switch (method) {
                    case "initialize" -> respond(id, Map.of(
                            "protocolVersion", "2024-11-05",
                            "capabilities", Map.of("tools", Map.of()),
                            "serverInfo", Map.of(
                                    "name", "mcp-atlassian",
                                    "version", "wrong-version".equals(mode) ? "0.25.1" : "0.25.2")));
                    case "tools/list" -> respond(id, Map.of(
                            "tools", List.of(Map.of(
                                    "name", "jira_get_issue",
                                    "description", "Read one synthetic issue",
                                    "inputSchema", Map.of(
                                            "type", "object", "properties", Map.of())))));
                    case "tools/call" -> respond(id,
                            toolResult(mode, validEnvironment, validArguments, request));
                    default -> respondError(id, -32601, "Method not found");
                }
            }
        }
    }

    static Map<String, Object> syntheticIssue() {
        return syntheticIssue("Synthetic summary");
    }

    private static Map<String, Object> syntheticIssue(String summary) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("summary", summary);
        fields.put("status", Map.of("name", "Open"));
        fields.put("description", "Synthetic description");
        fields.put("issuetype", Map.of("name", "Story"));
        Map<String, Object> criteria = new LinkedHashMap<>();
        criteria.put("value", null);
        fields.put("customfield_12700", criteria);
        return Map.of("key", "DOCS-12", "fields", fields);
    }

    private static Map<String, Object> toolResult(
            String mode, boolean validEnvironment, boolean validArguments, Map<?, ?> request) {
        Map<?, ?> params = request.get("params") instanceof Map<?, ?> map ? map : Map.of();
        String name = String.valueOf(params.get("name"));
        Map<?, ?> arguments = params.get("arguments") instanceof Map<?, ?> map ? map : Map.of();
        boolean approvedCall = "jira_get_issue".equals(name)
                && "DOCS-12".equals(arguments.get("issue_key"))
                && Integer.valueOf(0).equals(arguments.get("comment_limit"))
                && Boolean.FALSE.equals(arguments.get("update_history"))
                && arguments.get("fields") instanceof List<?>;
        if (!validEnvironment) {
            return errorResult("HTTP 401");
        }
        if (!validArguments) {
            return errorResult("HTTP 403");
        }
        if (!approvedCall) {
            return errorResult("HTTP 404");
        }
        if ("invalid-arguments".equals(mode)) {
            return Map.of(
                    "content", List.of(Map.of("type", "text", "text", "contract violation")),
                    "isError", true);
        }
        if (Set.of("401", "403", "404", "500").contains(mode)) {
            return Map.of(
                    "content", List.of(Map.of("type", "text", "text", "HTTP " + mode)),
                    "isError", true);
        }
        if ("malformed".equals(mode)) {
            return Map.of(
                    "content", List.of(Map.of("type", "text", "text", "synthetic result")),
                    "structuredContent", "not an issue object",
                    "isError", false);
        }
        Map<String, Object> issue = "secret".equals(mode)
                ? syntheticIssue(System.getenv("JIRA_PERSONAL_TOKEN"))
                : syntheticIssue();
        return Map.of(
                "content", List.of(Map.of("type", "text", "text", "synthetic result")),
                "structuredContent", issue,
                "isError", false);
    }

    private static Map<String, Object> errorResult(String text) {
        return Map.of("content", List.of(Map.of("type", "text", "text", text)),
                "isError", true);
    }

    private static boolean emptyEnvFile(String[] args) {
        for (int index = 0; index + 1 < args.length; index++) {
            if ("--env-file".equals(args[index])) {
                try {
                    return Files.size(Path.of(args[index + 1])) == 0;
                } catch (Exception exception) {
                    return false;
                }
            }
        }
        return false;
    }

    private static void respond(Object id, Object result) throws Exception {
        System.out.println(JSON.writeValueAsString(Map.of(
                "jsonrpc", "2.0", "id", id, "result", result)));
        System.out.flush();
    }

    private static void respondError(Object id, int code, String message) throws Exception {
        System.out.println(JSON.writeValueAsString(Map.of(
                "jsonrpc", "2.0", "id", id,
                "error", Map.of("code", code, "message", message))));
        System.out.flush();
    }

    private static boolean contains(String[] values, String expected) {
        return java.util.Arrays.asList(values).contains(expected);
    }
}
