package io.permit.client.internal;

import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpRequest;
import java.util.regex.Pattern;

/**
 * The Permit API or a PDP: its base URL and the API key for it.
 *
 * <p>This is the only class that builds a URL or attaches the API key, so the key goes only to a
 * configured host.
 */
public final class Endpoint {
    private static final Pattern TRAILING_SLASHES = Pattern.compile("/+$");
    private static final Pattern LOOPBACK_ADDRESS = Pattern.compile("127(\\.[0-9]{1,3}){3}");
    private static final String CLOUD_PDP = "cloudpdp.api.permit.io";
    private static final int MAX_PORT = 65535;

    private final Route.KeyRule keyRule;
    private final URI baseUrl;
    private final Secret apiKey;
    private final Redactor redactor;

    private Endpoint(Route.KeyRule keyRule, URI baseUrl, Secret apiKey) {
        this.keyRule = keyRule;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.redactor = new Redactor(apiKey);
    }

    /**
     * Creates the endpoint of the Permit API.
     *
     * @param setting the option or environment variable that gave the URL, for the error
     * @param url the base URL, which can have a path
     * @param apiKey the API key
     * @return the endpoint
     * @throws IllegalArgumentException if the URL is not usable. The message does not quote it.
     */
    public static Endpoint api(String setting, String url, Secret apiKey) {
        return new Endpoint(Route.KeyRule.API, parse(setting, url), apiKey);
    }

    /**
     * Creates the endpoint of a PDP.
     *
     * @param setting the option or environment variable that gave the URL, for the error
     * @param url the base URL, which can have a path
     * @param apiKey the API key
     * @return the endpoint
     * @throws IllegalArgumentException if the URL is not usable. The message does not quote it.
     */
    public static Endpoint pdp(String setting, String url, Secret apiKey) {
        return new Endpoint(Route.KeyRule.PDP, parse(setting, url), apiKey);
    }

    /**
     * Starts a request to this endpoint, with the URL and the API key set.
     *
     * @param route the operation
     * @param query the query parameters
     * @param keys a key for each placeholder of the route, in order
     * @return the request, which still needs a method
     * @throws IllegalArgumentException if a key is not safe to send
     */
    public HttpRequest.Builder request(Route route, Query query, @Nullable String... keys) {
        String url = baseUrl + route.path(keyRule, keys);
        String parameters = query.encoded();
        return HttpRequest.newBuilder(
                        URI.create(parameters.isEmpty() ? url : url + "?" + parameters))
                .setHeader("Authorization", "Bearer " + apiKey.reveal());
    }

    /**
     * Returns whether this is a PDP.
     *
     * @return false for the Permit API
     */
    public boolean isPdp() {
        return keyRule == Route.KeyRule.PDP;
    }

    /**
     * Returns whether requests send the API key over a network without encryption.
     *
     * @return false for https, and for a loopback host
     */
    public boolean sendsKeyInClear() {
        return !isHttps() && !isLoopback();
    }

    private boolean isHttps() {
        return baseUrl.getScheme().equalsIgnoreCase("https");
    }

    /**
     * Returns whether the host is the machine or container that the client runs in.
     *
     * @return whether the host is a loopback name or address
     */
    public boolean isLoopback() {
        String host = baseUrl.getHost();
        return host.equalsIgnoreCase("localhost")
                || LOOPBACK_ADDRESS.matcher(host).matches()
                || host.equals("[::1]");
    }

    /**
     * Returns whether this is the cloud PDP, which serves no facts.
     *
     * @return whether the host is that of the cloud PDP
     */
    public boolean isCloudPdp() {
        String host = baseUrl.getHost();
        return host.equalsIgnoreCase(CLOUD_PDP) || host.equalsIgnoreCase(CLOUD_PDP + ".");
    }

    /**
     * Returns the scheme, host and port, to show in a message.
     *
     * @return the address without its path
     */
    public String address() {
        return baseUrl.getScheme() + "://" + baseUrl.getRawAuthority();
    }

    /**
     * Returns the redactor for text about this endpoint.
     *
     * @return the redactor
     */
    public Redactor redactor() {
        return redactor;
    }

    @Override
    public String toString() {
        return (isPdp() ? "PDP " : "API ") + redactor.clean(address());
    }

    private static URI parse(String setting, String url) {
        URI uri;
        try {
            uri = new URI(TRAILING_SLASHES.matcher(url).replaceFirst(""));
        } catch (URISyntaxException e) {
            // The cause would quote the URL, which can hold a credential.
            throw invalid(setting, "is not a valid URL. Check it for spaces and line breaks");
        }
        String scheme = uri.getScheme();
        if (scheme == null
                || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw invalid(setting, "must start with http:// or https://");
        }
        if (uri.getRawAuthority() != null && uri.getRawAuthority().contains("@")) {
            throw invalid(setting, "must not hold a user name or password");
        }
        if (uri.getHost() == null || uri.getPort() == 0 || uri.getPort() > MAX_PORT) {
            throw invalid(
                    setting,
                    "needs a valid host and port. Java does not accept an underscore in a host"
                            + " name, so give a container a service name or network alias without"
                            + " one");
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw invalid(setting, "must not hold a query or a fragment");
        }
        if (!uri.normalize().equals(uri)) {
            throw invalid(setting, "must not hold an empty or dot segment in its path");
        }
        return URI.create(uri.toASCIIString());
    }

    private static IllegalArgumentException invalid(String setting, String why) {
        return new IllegalArgumentException(setting + " " + why);
    }
}
