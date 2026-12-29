package docsync.domain.security;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public final class OriginPolicy {

    private static final String RESOURCE = "/allowed-origins.txt";
    private final Set<Origin> allowedOrigins;

    OriginPolicy(Collection<URI> allowedOrigins) {
        Objects.requireNonNull(allowedOrigins, "allowedOrigins");
        Set<Origin> normalized = new HashSet<>();
        for (URI origin : allowedOrigins) {
            Objects.requireNonNull(origin, "origin");
            if (origin.getRawPath() != null && !origin.getRawPath().isEmpty()
                    && !"/".equals(origin.getRawPath())) {
                throw new IllegalArgumentException("Allowed origin must not include a path");
            }
            if (origin.getRawQuery() != null || origin.getRawFragment() != null) {
                throw new IllegalArgumentException("Allowed origin must not include a query or fragment");
            }
            normalized.add(normalize(origin));
        }
        this.allowedOrigins = Set.copyOf(normalized);
    }

    public static OriginPolicy loadDefault() throws IOException {
        InputStream resource = OriginPolicy.class.getResourceAsStream(RESOURCE);
        if (resource == null) {
            throw new IOException("Allowed-origins resource is missing");
        }

        Set<URI> origins = new HashSet<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resource, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String value = line.trim();
                if (!value.isEmpty() && !value.startsWith("#")) {
                    try {
                        origins.add(URI.create(value));
                    } catch (IllegalArgumentException exception) {
                        throw new IOException("Allowed-origins resource contains an invalid entry", exception);
                    }
                }
            }
        }
        try {
            return new OriginPolicy(origins);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Allowed-origins resource contains an invalid entry", exception);
        }
    }

    public boolean allows(URI candidate) {
        if (candidate == null) {
            return false;
        }
        try {
            String path = candidate.getRawPath();
            return (path == null || path.isEmpty() || "/".equals(path))
                    && candidate.getRawQuery() == null
                    && candidate.getRawFragment() == null
                    && allowedOrigins.contains(normalize(candidate));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    public boolean allows(String candidate) {
        if (candidate == null) {
            return false;
        }
        try {
            return allows(URI.create(candidate));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static Origin normalize(URI uri) {
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(scheme) || uri.getRawUserInfo() != null
                || host == null || host.isBlank() || host.endsWith(".") || host.contains("*")
                || isIpLiteral(host)) {
            throw new IllegalArgumentException("Origin is not an allowed HTTPS DNS origin");
        }
        int port = uri.getPort() == -1 ? 443 : uri.getPort();
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Origin port is invalid");
        }
        return new Origin(scheme.toLowerCase(Locale.ROOT), host.toLowerCase(Locale.ROOT), port);
    }

    private static boolean isIpLiteral(String host) {
        return host.startsWith("[") || host.matches("[0-9.]+")
                || host.matches("(?i)0x[0-9a-f]+");
    }

    private record Origin(String scheme, String host, int port) {
    }
}
