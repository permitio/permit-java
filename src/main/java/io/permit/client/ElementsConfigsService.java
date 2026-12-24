package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ElementsConfigCreate;
import io.permit.client.model.ElementsConfigRead;
import io.permit.client.model.ElementsConfigUpdate;

import java.util.ArrayList;
import java.util.List;

/**
 * The configurations of Permit Elements. Get it from {@link Permit#elementsConfigs()}.
 *
 * <p>Early access: the API may change, and this client with it, also in a minor release.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ElementsConfigsExample.java">ElementsConfigsExample</a>
 */
public final class ElementsConfigsService {
    private static final Route LIST =
            new Route("list_elements_configs", "GET", "/v2/elements/{proj_id}/{env_id}/config");
    private static final Route GET =
            new Route(
                    "get_elements_config",
                    "GET",
                    "/v2/elements/{proj_id}/{env_id}/config/{elements_config_id}");
    private static final Route CREATE =
            new Route("create_elements_config", "POST", "/v2/elements/{proj_id}/{env_id}/config");
    private static final Route UPDATE =
            new Route(
                    "update_elements_config",
                    "PATCH",
                    "/v2/elements/{proj_id}/{env_id}/config/{elements_config_id}");
    private static final Route DELETE =
            new Route(
                    "delete_elements_config",
                    "DELETE",
                    "/v2/elements/{proj_id}/{env_id}/{elements_config_id}");

    private final Caller api;

    ElementsConfigsService(Caller api) {
        this.api = api;
    }

    /**
     * Returns one page of the configurations.
     *
     * @param options the page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ElementsConfigRead> list(ListOptions options) {
        return api.list(
                Call.inScope(LIST), options, ModelAccess.codecs().decodeElementsConfigRead());
    }

    /**
     * Reads the first page of the configurations, as {@link #list(ListOptions)} does with the
     * default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ElementsConfigRead> list() {
        return list(ListOptions.DEFAULT);
    }

    /**
     * Returns all configurations, from the page of the options on. Only reading them sends
     * requests.
     *
     * @param options where to start, and the size of a page
     * @return the configurations
     */
    public Paged<ElementsConfigRead> all(ListOptions options) {
        return api.all(
                Call.inScope(LIST),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeElementsConfigRead());
    }

    /**
     * Returns all configurations, as {@link #all(ListOptions)} does with the default options. Only
     * reading them sends requests.
     *
     * @return the configurations
     */
    public Paged<ElementsConfigRead> all() {
        return all(ListOptions.DEFAULT);
    }

    /**
     * Returns a configuration.
     *
     * @param config the key or ID of the configuration
     * @return the configuration
     * @throws NotFoundException if there is no such configuration
     * @throws PermitException if the call fails in another way
     */
    public ElementsConfigRead get(String config) {
        return api.call(Call.inScope(GET, config), ModelAccess.codecs().decodeElementsConfigRead());
    }

    /**
     * Creates a configuration.
     *
     * @param config the new configuration
     * @return the configuration that was created. Its {@code rolesToLevels()} leaves out the roles
     *     of the new configuration. {@link #get} returns them.
     * @throws ConflictException if the key is taken
     * @throws PermitException if the call fails in another way
     */
    public ElementsConfigRead create(ElementsConfigCreate config) {
        String body = JsonOutput.write(config, ModelAccess.codecs().encodeElementsConfigCreate());
        return api.call(
                Call.inScope(CREATE).withBody(body).withSecrets(secrets(body)),
                ModelAccess.codecs().decodeElementsConfigRead());
    }

    /**
     * Changes a configuration. A webhook in the update replaces both the URL and the bearer token
     * of the old one, so a webhook without a token removes the token.
     *
     * <p>A role that {@code rolesToLevels} leaves out keeps its level. To take the level of a role
     * away, list the role under {@code HIDDEN}.
     *
     * @param config the key or ID of the configuration
     * @param update what to change
     * @return the configuration after the change. Its {@code rolesToLevels()} leaves out the roles
     *     that had no level before. {@link #get} returns them.
     * @throws NotFoundException if there is no such configuration
     * @throws PermitException if the call fails in another way
     */
    public ElementsConfigRead update(String config, ElementsConfigUpdate update) {
        String body = JsonOutput.write(update, ModelAccess.codecs().encodeElementsConfigUpdate());
        return api.call(
                Call.inScope(UPDATE, config).withBody(body).withSecrets(secrets(body)),
                ModelAccess.codecs().decodeElementsConfigRead());
    }

    /**
     * Deletes a configuration.
     *
     * @param config the key or ID of the configuration
     * @throws NotFoundException if there is no such configuration, unless an earlier attempt of
     *     this call may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails in another way
     */
    public void delete(String config) {
        api.run(Call.inScope(DELETE, config));
    }

    /**
     * Returns the URL and the bearer token of the webhook in a body. The URL can hold a credential
     * too. They come from the body because the models that are sent have no accessors.
     */
    private static List<String> secrets(String body) {
        return JsonInput.parse(
                body,
                in -> {
                    List<String> secrets = new ArrayList<>();
                    in.beginObject("ElementsConfig");
                    while (in.hasNext()) {
                        if (in.nextName().equals("webhook")) {
                            secrets.addAll(in.read(JsonInput.map(JsonInput::string)).values());
                        } else {
                            in.skip();
                        }
                    }
                    in.endObject();
                    return secrets;
                });
    }
}
