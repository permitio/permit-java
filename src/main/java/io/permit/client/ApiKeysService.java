package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Resend;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ApiKeyCreate;
import io.permit.client.model.ApiKeyRead;

/**
 * The API keys of the organization. The scope of the client does not apply here.
 *
 * <p>To read, create, delete or rotate a key, the client needs an API key with admin access to the
 * organization, project or environment that the key is for. {@link #list} and {@link
 * #getEnvironmentKey} say what they need.
 *
 * <p>The secret of a key is a {@link io.permit.client.model.Secret}, which does not print. Read it
 * with {@link io.permit.client.model.Secret#reveal()}.
 *
 * <p>Get this service from {@link Permit#apiKeys()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ApiKeysExample.java">ApiKeysExample</a>
 */
public final class ApiKeysService {
    private static final Route LIST = new Route("list_api_keys", "GET", "/v2/api-key");
    private static final Route GET = new Route("get_api_key", "GET", "/v2/api-key/{api_key_id}");
    private static final Route GET_ENVIRONMENT_KEY =
            new Route("get_environment_api_key", "GET", "/v2/api-key/{proj_id}/{env_id}");
    private static final Route CREATE = new Route("create_api_key", "POST", "/v2/api-key");
    private static final Route DELETE =
            new Route("delete_api_key", "DELETE", "/v2/api-key/{api_key_id}");
    private static final Route ROTATE_SECRET =
            new Route(
                    "rotate_api_key",
                    "POST",
                    "/v2/api-key/{api_key_id}/rotate-secret",
                    Resend.NEVER);

    private final Caller api;

    ApiKeysService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the API keys, without their secrets. {@link #get} returns the secret of a
     * key. This needs an API key of the organization with admin access.
     *
     * @param options which keys and which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ApiKeyRead> list(ApiKeyListOptions options) {
        return api.list(
                Call.of(LIST).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeApiKeyRead());
    }

    /**
     * Reads the first page of the API keys, without their secrets, as {@link
     * #list(ApiKeyListOptions)} does with the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ApiKeyRead> list() {
        return list(ApiKeyListOptions.builder().build());
    }

    /**
     * Returns all API keys, without their secrets. Only reading them sends requests.
     *
     * @param options which keys to read, the page to start at and the size of a page
     * @return the keys
     */
    public Paged<ApiKeyRead> all(ApiKeyListOptions options) {
        return api.all(
                Call.of(LIST).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeApiKeyRead());
    }

    /**
     * Returns all API keys, without their secrets, as {@link #all(ApiKeyListOptions)} does with the
     * default options. Only reading them sends requests.
     *
     * @return the keys
     */
    public Paged<ApiKeyRead> all() {
        return all(ApiKeyListOptions.builder().build());
    }

    /**
     * Returns an API key with its secret.
     *
     * @param apiKeyId the ID of the key
     * @return the key
     * @throws IllegalArgumentException if the ID is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash.
     *     Also if it is {@code scope}, which leads to {@link Permit#getScope()}.
     * @throws NotFoundException if there is no such key
     * @throws PermitException if the call fails
     */
    public ApiKeyRead get(String apiKeyId) {
        if ("scope".equals(apiKeyId)) {
            throw new IllegalArgumentException(
                    "The API does not read scope as the ID of a key. For the scope of the client,"
                            + " call getScope of Permit.");
        }
        return api.call(Call.of(GET, apiKeyId), ModelAccess.codecs().decodeApiKeyRead());
    }

    /**
     * Returns the API key of an environment with its secret. A PDP of the environment uses this
     * key. The client needs an API key with write or admin access to the environment.
     *
     * @param project the key or ID of the project
     * @param environment the key or ID of the environment
     * @return the key
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such project or environment
     * @throws PermitException if the call fails
     */
    public ApiKeyRead getEnvironmentKey(String project, String environment) {
        return api.call(
                Call.of(GET_ENVIRONMENT_KEY, project, environment),
                ModelAccess.codecs().decodeApiKeyRead());
    }

    /**
     * Creates an API key.
     *
     * @param apiKey the key to create
     * @return the new key with its secret
     * @throws PermitException if the call fails
     */
    public ApiKeyRead create(ApiKeyCreate apiKey) {
        String body = JsonOutput.write(apiKey, ModelAccess.codecs().encodeApiKeyCreate());
        return api.call(Call.of(CREATE).withBody(body), ModelAccess.codecs().decodeApiKeyRead());
    }

    /**
     * Deletes an API key. Every client and PDP that uses the key loses access. The API refuses to
     * delete the key of an environment that {@link #getEnvironmentKey} returns.
     *
     * @param apiKeyId the ID of the key
     * @throws IllegalArgumentException if the ID is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ForbiddenException if the API does not allow deleting the key
     * @throws NotFoundException if there is no such key, unless an earlier attempt of this call may
     *     have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String apiKeyId) {
        api.run(Call.of(DELETE, apiKeyId));
    }

    /**
     * Gives an API key a new secret, and revokes the old one. A client that uses the key needs to
     * be built again with the new secret.
     *
     * <p>The request is sent once, whatever the {@link RetryPolicy} says, because each rotation
     * revokes the secret of the one before. After a {@link PermitConnectionException} or a {@link
     * ServerException} the key can have a new secret, which {@link #get} returns. If this client
     * uses the key itself, its old secret may no longer work, so read the new one with another API
     * key.
     *
     * @param apiKeyId the ID of the key
     * @return the key with its new secret
     * @throws IllegalArgumentException if the ID is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such key
     * @throws PermitException if the call fails
     */
    public ApiKeyRead rotateSecret(String apiKeyId) {
        return api.call(Call.of(ROTATE_SECRET, apiKeyId), ModelAccess.codecs().decodeApiKeyRead());
    }
}
