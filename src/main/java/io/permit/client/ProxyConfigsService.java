package io.permit.client;

import static java.nio.charset.StandardCharsets.UTF_8;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ProxyConfigCreate;
import io.permit.client.model.ProxyConfigRead;
import io.permit.client.model.ProxyConfigUpdate;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * The proxy configs of an environment. A proxy config has the credential that the Permit proxy adds
 * to the requests it sends on to a backend service, and the rules that map a request to a resource
 * and an action.
 *
 * <p>The credential is a {@link io.permit.client.model.ProxyConfigSecret}, which does not print.
 * Read a bearer token or a user name and password with {@link
 * io.permit.client.model.ProxyConfigSecret#revealText()}, and headers with {@link
 * io.permit.client.model.ProxyConfigSecret#revealHeaders()}. If the API key of the client cannot
 * change proxy configs, the API gives the text {@code ********} in place of the credential.
 *
 * <p>Get this service from {@link Permit#proxyConfigs()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ProxyConfigsExample.java">ProxyConfigsExample</a>
 */
public final class ProxyConfigsService {
    private static final Route LIST =
            new Route("list_proxy_configs", "GET", "/v2/facts/{proj_id}/{env_id}/proxy_configs");
    private static final Route GET =
            new Route(
                    "get_proxy_config",
                    "GET",
                    "/v2/facts/{proj_id}/{env_id}/proxy_configs/{proxy_config_id}");
    private static final Route CREATE =
            new Route("create_proxy_config", "POST", "/v2/facts/{proj_id}/{env_id}/proxy_configs");
    private static final Route UPDATE =
            new Route(
                    "update_proxy_config",
                    "PATCH",
                    "/v2/facts/{proj_id}/{env_id}/proxy_configs/{proxy_config_id}");
    private static final Route DELETE =
            new Route(
                    "delete_proxy_config",
                    "DELETE",
                    "/v2/facts/{proj_id}/{env_id}/proxy_configs/{proxy_config_id}");

    private final Caller api;

    ProxyConfigsService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the proxy configs.
     *
     * @param options which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ProxyConfigRead> list(ListOptions options) {
        return api.list(Call.inScope(LIST), options, ModelAccess.codecs().decodeProxyConfigRead());
    }

    /**
     * Reads the first page of the proxy configs, as {@link #list(ListOptions)} does with the
     * default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ProxyConfigRead> list() {
        return list(ListOptions.DEFAULT);
    }

    /**
     * Returns all proxy configs. Only reading them sends requests.
     *
     * @param options the page to start at and the size of a page
     * @return the proxy configs
     */
    public Paged<ProxyConfigRead> all(ListOptions options) {
        return api.all(
                Call.inScope(LIST),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeProxyConfigRead());
    }

    /**
     * Returns all proxy configs, as {@link #all(ListOptions)} does with the default options. Only
     * reading them sends requests.
     *
     * @return the proxy configs
     */
    public Paged<ProxyConfigRead> all() {
        return all(ListOptions.DEFAULT);
    }

    /**
     * Returns a proxy config.
     *
     * @param proxyConfig the key or ID of the proxy config
     * @return the proxy config
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such proxy config
     * @throws PermitException if the call fails
     */
    public ProxyConfigRead get(String proxyConfig) {
        return api.call(
                Call.inScope(GET, proxyConfig), ModelAccess.codecs().decodeProxyConfigRead());
    }

    /**
     * Creates a proxy config. The secret also gives it the auth mechanism. For a proxy config
     * without a credential, clear both.
     *
     * <p>The API also creates the resources, actions and attributes that the mapping rules name and
     * the environment does not have. {@link #update} does not.
     *
     * @param proxyConfig the proxy config to create
     * @return the new proxy config
     * @throws IllegalArgumentException if the secret is a text with a colon that was read from a
     *     proxy config, and the auth mechanism is not set. Also if the secret was read and has no
     *     credential in it.
     * @throws ConflictException if there is a proxy config with the key
     * @throws ForbiddenException if the API key may not do this, or a policy guard protects the
     *     environment
     * @throws ValidationException if the API does not accept a value
     * @throws PermitException if the call fails
     */
    public ProxyConfigRead create(ProxyConfigCreate proxyConfig) {
        String body = JsonOutput.write(proxyConfig, ModelAccess.codecs().encodeProxyConfigCreate());
        Map<String, @Nullable Object> config = JsonInput.parse(body, JsonInput::object);
        // Without an auth mechanism, the API takes any text for a bearer token.
        if (!config.containsKey("auth_mechanism")
                && config.get("secret") instanceof String text
                && text.contains(":")) {
            throw new IllegalArgumentException(
                    "The secret was read from a proxy config, and can be a bearer token or a user"
                            + " name and password. Also set the auth mechanism of that proxy"
                            + " config.");
        }
        return api.call(
                withBody(Call.inScope(CREATE), body), ModelAccess.codecs().decodeProxyConfigRead());
    }

    /**
     * Changes the fields of a proxy config that are set in the update. A new secret also changes
     * the auth mechanism to its own. To remove the credential, clear both.
     *
     * <p>A mapping rule replaces the rule with the same URL and HTTP method, or is added if there
     * is none. A rule with {@code shouldDelete} removes that rule. The proxy config keeps its other
     * rules. If it has several rules with the same URL and HTTP method, such as for different
     * headers, an update with any mapping rule keeps only the last of them.
     *
     * @param proxyConfig the key or ID of the proxy config
     * @param update the fields to change
     * @return the changed proxy config
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash.
     *     Also if the secret was read from a proxy config and has no credential in it.
     * @throws NotFoundException if there is no such proxy config
     * @throws ForbiddenException if the API key may not do this, or a policy guard protects the
     *     environment
     * @throws ValidationException if the API does not accept a value
     * @throws PermitException if the call fails
     */
    public ProxyConfigRead update(String proxyConfig, ProxyConfigUpdate update) {
        String body = JsonOutput.write(update, ModelAccess.codecs().encodeProxyConfigUpdate());
        return api.call(
                withBody(Call.inScope(UPDATE, proxyConfig), body),
                ModelAccess.codecs().decodeProxyConfigRead());
    }

    /**
     * Deletes a proxy config.
     *
     * @param proxyConfig the key or ID of the proxy config
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such proxy config, unless an earlier attempt of this
     *     call may have deleted it, see {@link RetryPolicy}
     * @throws ForbiddenException if the API key may not do this, or a policy guard protects the
     *     environment
     * @throws PermitException if the call fails
     */
    public void delete(String proxyConfig) {
        api.run(Call.inScope(DELETE, proxyConfig));
    }

    /**
     * Returns a call with a body, and with what the body holds that no exception may show: the
     * secret at any length, and the longer headers that the mapping rules match. They come from the
     * body because the models that are sent have no accessors for them.
     */
    private static Call withBody(Call call, String body) {
        Map<String, @Nullable Object> config = JsonInput.parse(body, JsonInput::object);
        return call.withBody(body)
                .withSecrets(secrets(config.get("secret")))
                .withPossibleSecrets(matchedHeaders(config.get("mapping_rules")));
    }

    private static List<String> secrets(@Nullable Object secret) {
        List<String> secrets = new ArrayList<>();
        if (secret instanceof String text) {
            secrets.add(text);
            // An update can leave out the auth mechanism, so any text with a colon counts as a
            // user name and a password. Basic auth sends these in base64.
            int colon = text.indexOf(':');
            if (colon >= 0) {
                secrets.add(text.substring(colon + 1));
                secrets.add(Base64.getEncoder().encodeToString(text.getBytes(UTF_8)));
            }
        } else if (secret instanceof Map<?, ?> headers) {
            for (Object value : headers.values()) secrets.add(String.valueOf(value));
        }
        return secrets;
    }

    private static List<String> matchedHeaders(@Nullable Object mappingRules) {
        List<String> values = new ArrayList<>();
        if (!(mappingRules instanceof List<?> rules)) return values;
        for (Object rule : rules) {
            if (rule instanceof Map<?, ?> fields
                    && fields.get("headers") instanceof Map<?, ?> headers) {
                for (Object value : headers.values()) values.add(String.valueOf(value));
            }
        }
        return values;
    }
}
