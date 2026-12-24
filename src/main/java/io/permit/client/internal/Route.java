package io.permit.client.internal;

import org.jspecify.annotations.Nullable;

import java.util.regex.Pattern;

/**
 * An API operation and its path template, such as {@code /v2/facts/{proj_id}/{env_id}/users}.
 *
 * @param operation the name that errors and the log show, such as {@code get_user}
 * @param method the HTTP method
 * @param template the path with a placeholder for each key
 * @param resend when the SDK can send the request again
 * @param containerOnly whether the PDP container serves it and the cloud PDP does not
 */
public record Route(
        String operation, String method, String template, Resend resend, boolean containerOnly) {
    private static final Pattern TEMPLATE = Pattern.compile("(/([A-Za-z0-9_.-]+|\\{[a-z0-9_]+}))+");
    private static final String API_FACTS = "/v2/facts/{proj_id}/{env_id}/";
    private static final String PDP_FACTS = "/facts/";
    private static final Pattern ESCAPE = Pattern.compile("%[0-9A-Fa-f]{2}");
    private static final String NOT_SENT = ", which this client does not send";

    /** Checks the template, which the SDK writes. */
    public Route {
        if (!TEMPLATE.matcher(template).matches()) {
            throw new IllegalArgumentException("Invalid path template " + template);
        }
    }

    /**
     * Creates a route that is sent again under its own rule.
     *
     * @param operation the name that errors and the log show
     * @param method the HTTP method
     * @param template the path with a placeholder for each key
     * @param resend when to send a request again
     */
    public Route(String operation, String method, String template, Resend resend) {
        this(operation, method, template, resend, false);
    }

    /**
     * Returns this route as one that only the PDP container serves, and not the cloud PDP.
     *
     * @return the new route
     */
    public Route onlyInContainer() {
        return new Route(operation, method, template, resend, true);
    }

    /**
     * Returns this route with another rule for sending a request again.
     *
     * @param rule the rule
     * @return the new route
     */
    public Route withResend(Resend rule) {
        return new Route(operation, method, template, rule, containerOnly);
    }

    /**
     * Creates a route that is sent again as its method allows: GET, PUT and DELETE after any
     * failure that may pass, and other methods only if the server refused the request.
     *
     * @param operation the name that errors and the log show
     * @param method the HTTP method
     * @param template the path with a placeholder for each key
     */
    public Route(String operation, String method, String template) {
        this(operation, method, template, Resend.of(method));
    }

    /** Which keys a path can hold. */
    enum KeyRule {
        /** For calls to the Permit API. */
        API,
        /** For calls through the PDP. It refuses more characters. */
        PDP
    }

    /**
     * Checks a key that the paths of many calls will hold.
     *
     * @param name what the key is, for the error
     * @param key the key
     * @throws IllegalArgumentException if a call to the API or through the PDP refuses it
     */
    public static void checkKey(String name, @Nullable String key) {
        encode(name, key, KeyRule.PDP);
    }

    /**
     * Returns the route that the PDP container serves for a route of the facts API. The container
     * acts on the environment of its own API key, so the path has no project or environment.
     *
     * @return the new route, with the same name
     * @throws IllegalStateException if this is not a route of the facts API
     */
    Route throughPdp() {
        if (!template.startsWith(API_FACTS)) {
            throw new IllegalStateException(operation + " is not an operation of the facts API");
        }
        String path = PDP_FACTS + template.substring(API_FACTS.length());
        return new Route(operation, method, path, resend).onlyInContainer();
    }

    /** Returns whether the path has a placeholder. */
    boolean needs(String placeholder) {
        return template.contains("/{" + placeholder + "}");
    }

    /**
     * Returns the path with each key encoded as one segment.
     *
     * @throws IllegalArgumentException if a key is refused. The message names the placeholder and
     *     not the key.
     */
    String path(KeyRule rule, @Nullable String... keys) {
        StringBuilder path = new StringBuilder();
        int next = 0;
        for (String segment : template.substring(1).split("/", -1)) {
            path.append('/');
            if (!segment.startsWith("{")) {
                path.append(segment);
                continue;
            }
            if (next == keys.length) throw wrongKeyCount(keys.length);
            String placeholder = segment.substring(1, segment.length() - 1);
            path.append(encode(operation + ": " + placeholder, keys[next++], rule));
        }
        if (next != keys.length) throw wrongKeyCount(keys.length);
        return path.toString();
    }

    private static String encode(String name, @Nullable String key, KeyRule rule) {
        if (key == null) throw refused(name, "is null");
        if (key.isBlank()) throw refused(name, "is blank");
        for (String part : key.split("\\\\", -1)) {
            if (part.equals(".") || part.equals("..")) {
                throw refused(name, "has a dot segment" + NOT_SENT);
            }
        }
        if (key.indexOf('/') >= 0) throw refused(name, "holds a slash" + NOT_SENT);
        if (rule == KeyRule.PDP) checkForPdp(name, key);
        String encoded = PercentEncoder.encode(key);
        if (encoded == null) throw refused(name, "is not valid Unicode text");
        return encoded;
    }

    private static void checkForPdp(String name, String key) {
        if (key.chars().anyMatch(c -> "\\?#".indexOf(c) >= 0 || Character.isISOControl(c))) {
            throw refused(name, "holds one of \\ ? # or a control character" + NOT_SENT);
        }
        if (ESCAPE.matcher(key).find()) {
            throw refused(name, "holds a percent escape such as %2F" + NOT_SENT);
        }
        if (key.endsWith(";")) throw refused(name, "ends with a semicolon" + NOT_SENT);
    }

    private static IllegalArgumentException refused(String name, String why) {
        return new IllegalArgumentException(name + " " + why);
    }

    private IllegalArgumentException wrongKeyCount(int count) {
        return new IllegalArgumentException(
                operation + ": " + count + " keys do not fill the path " + template);
    }
}
