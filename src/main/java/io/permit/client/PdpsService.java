package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Resend;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.PdpConfigRead;
import io.permit.client.model.PdpDataRefreshRequest;
import io.permit.client.model.PdpDataRefreshResponse;

/**
 * The configurations of the PDPs of an environment. A refresh tells PDPs to read all their data
 * again now, for example after a change in an external data source. A refresh needs an API key with
 * write or admin access to the environment.
 *
 * <p>Get this service from {@link Permit#pdps()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/PdpsExample.java">PdpsExample</a>
 */
public final class PdpsService {
    private static final Route LIST =
            new Route("list_pdp_configs", "GET", "/v2/pdps/{proj_id}/{env_id}/configs");

    // A second refresh only makes the PDPs read the same data again.
    private static final Route REFRESH =
            new Route(
                    "refresh_environment_pdp_data",
                    "POST",
                    "/v2/pdps/{proj_id}/{env_id}/configs/refresh",
                    Resend.IF_FAILED);
    private static final Route REFRESH_PDP =
            new Route(
                    "refresh_pdp_data",
                    "POST",
                    "/v2/pdps/{proj_id}/{env_id}/configs/{pdp_id}/refresh",
                    Resend.IF_FAILED);

    private final Caller api;

    PdpsService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the PDP configurations. They do not have the API keys of the PDPs. {@link
     * ApiKeysService#getEnvironmentKey} returns the key of an environment.
     *
     * @param options which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<PdpConfigRead> list(ListOptions options) {
        return api.list(Call.inScope(LIST), options, ModelAccess.codecs().decodePdpConfigRead());
    }

    /**
     * Reads the first page of the PDP configurations, as {@link #list(ListOptions)} does with the
     * default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<PdpConfigRead> list() {
        return list(ListOptions.DEFAULT);
    }

    /**
     * Returns all PDP configurations, as {@link #list} does. Only reading them sends requests.
     *
     * @param options the page to start at and the size of a page
     * @return the configurations
     */
    public Paged<PdpConfigRead> all(ListOptions options) {
        return api.all(
                Call.inScope(LIST),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodePdpConfigRead());
    }

    /**
     * Returns all PDP configurations, as {@link #all(ListOptions)} does with the default options.
     * Only reading them sends requests.
     *
     * @return the configurations
     */
    public Paged<PdpConfigRead> all() {
        return all(ListOptions.DEFAULT);
    }

    /**
     * Tells every PDP of the environment to read its data again. This does not wait until they have
     * done so.
     *
     * @param request the reason, which the logs show. The API refuses a shard ID here.
     * @return the ID of the refresh and the PDP configurations it is for
     * @throws NotFoundException if the environment has no PDP configuration
     * @throws ValidationException if the request has a shard ID, or the environment has too many
     *     PDP configurations to refresh at once
     * @throws PermitException if the call fails
     */
    public PdpDataRefreshResponse refresh(PdpDataRefreshRequest request) {
        return refresh(Call.inScope(REFRESH), request);
    }

    /**
     * Tells the PDP of one configuration to read its data again. This does not wait until it has
     * done so.
     *
     * @param pdpId the ID of the PDP configuration
     * @param request the reason, which the logs show, and the shard to refresh. Without a shard,
     *     all of them read their data again.
     * @return the ID of the refresh and the PDP configuration it is for
     * @throws IllegalArgumentException if the ID is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such PDP configuration
     * @throws PermitException if the call fails
     */
    public PdpDataRefreshResponse refreshPdp(String pdpId, PdpDataRefreshRequest request) {
        return refresh(Call.inScope(REFRESH_PDP, pdpId), request);
    }

    private PdpDataRefreshResponse refresh(Call call, PdpDataRefreshRequest request) {
        String body = JsonOutput.write(request, ModelAccess.codecs().encodePdpDataRefreshRequest());
        return api.call(call.withBody(body), ModelAccess.codecs().decodePdpDataRefreshResponse());
    }
}
