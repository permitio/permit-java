package io.permit.client.internal;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Properties;

/** The headers that tell Permit which SDK sent a request. */
final class SdkHeaders {
    static final Map<String, String> ALL = headers(readVersion());

    private SdkHeaders() {}

    private static Map<String, String> headers(String version) {
        return Map.of(
                "User-Agent", "permit-java/" + version + " (Java " + Runtime.version() + ")",
                "X-Permit-Sdk-Language", "java",
                "X-Permit-Sdk-Version", "java:" + version);
    }

    private static String readVersion() {
        Properties properties = new Properties();
        try (InputStream file = SdkHeaders.class.getResourceAsStream("version.properties")) {
            if (file != null) properties.load(file);
        } catch (IOException e) {
            // A missing version must not stop a permission check.
            return "unknown";
        }
        return properties.getProperty("version", "unknown");
    }
}
