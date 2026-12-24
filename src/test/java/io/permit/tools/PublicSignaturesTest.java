package io.permit.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.google.gson.JsonObject;

import io.permit.client.PermitException;
import io.permit.client.internal.Secret;

import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/** The public API can name only JDK types, its own types and JSpecify annotations. */
class PublicSignaturesTest {
    private static final Pattern STRING = Pattern.compile("\"(?:[^\"\\\\]|\\\\.)*\"");
    private static final Pattern TYPE = Pattern.compile("\\b[a-z]\\w*(?:\\.\\w+)*\\.[A-Z][\\w.$]*");

    /** The one place that takes an HTTP type is the option for the application's own client. */
    private static final Pattern HTTP_CLIENT_OPTION =
            Pattern.compile(" httpClient\\(java\\.net\\.http\\.HttpClient \\w+\\)");

    public static final class Leaks {
        private Leaks() {}

        public static void gson(JsonObject value) {}

        public static List<HttpRequest> http() {
            return List.of();
        }

        public static void internal(Secret value) {}

        public static void httpClient(HttpClient client) {}

        public static HttpClient httpClient() {
            return HttpClient.newHttpClient();
        }

        public static String allowed(PermitException value) {
            return "";
        }
    }

    private static List<String> leaks(List<String> api) {
        return api.stream()
                .map(line -> STRING.matcher(line).replaceAll(""))
                .map(line -> HTTP_CLIENT_OPTION.matcher(line).replaceAll(""))
                .flatMap(line -> TYPE.matcher(line).results())
                .map(MatchResult::group)
                .filter(type -> !isAllowed(type))
                .toList();
    }

    private static boolean isAllowed(String type) {
        if (type.startsWith("java.")) return !type.startsWith("java.net.http.");
        if (type.equals("javax.net.ssl.SSLContext")) return true;
        if (type.startsWith("io.permit.client.")) {
            return !type.startsWith("io.permit.client.internal.");
        }
        return type.startsWith("org.jspecify.annotations.");
    }

    @Test
    void exposesOnlyAllowedTypes() throws Exception {
        List<String> api = ApiSnapshot.snapshot(SdkClasses.root(), "io.permit.client");
        assertFalse(api.isEmpty());
        assertEquals(List.of(), leaks(api));
    }

    @Test
    void findsEachKindOfLeak() {
        List<String> members = ApiSnapshot.describe(Leaks.class);
        assertEquals(
                List.of(
                        "com.google.gson.JsonObject",
                        "io.permit.client.internal.Secret",
                        "java.net.http.HttpClient",
                        "java.net.http.HttpRequest"),
                leaks(members.subList(1, members.size())).stream().sorted().toList());
    }
}
