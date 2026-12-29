package docsync.domain.security;

public enum StartupSetting {
    HTTP_CLIENT_LOG("jdk.httpclient.HttpClient.log"),
    INTERNAL_HTTPCLIENT_DEBUG("jdk.internal.httpclient.debug"),
    TLS_DEBUG("javax.net.debug");

    private final String propertyName;

    StartupSetting(String propertyName) {
        this.propertyName = propertyName;
    }

    public String propertyName() {
        return propertyName;
    }
}
