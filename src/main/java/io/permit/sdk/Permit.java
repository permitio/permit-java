package io.permit.sdk;

import io.permit.sdk.api.ApiClient;
import io.permit.sdk.api.ElementsApi;
import io.permit.sdk.api.PermitApiError;
import io.permit.sdk.enforcement.CheckQuery;
import io.permit.sdk.enforcement.Enforcer;
import io.permit.sdk.enforcement.GetUserPermissionsQuery;
import io.permit.sdk.enforcement.IEnforcerApi;
import io.permit.sdk.enforcement.Resource;
import io.permit.sdk.enforcement.TenantDetails;
import io.permit.sdk.enforcement.User;
import io.permit.sdk.enforcement.UserPermissions;
import io.permit.sdk.util.Context;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The {@code Permit} class represents the main entry point for interacting with the Permit.io SDK.
 *
 * <p>Example usage:
 *
 * <p>```java PermitConfig config = new PermitConfig.Builder("[YOUR_API_KEY]") // in production, you
 * might need to change this url to fit your deployment .withPdpAddress("http://localhost:7766") //
 * optionally, if you wish to get more debug messages to your log, set this to true
 * .withDebugMode(false) .build();
 *
 * <p>Permit permit = new Permit(config);
 *
 * <p>// `user123` is the user key User user = User.fromString("user123"); // `document` is the
 * resource key, where resource is meant as a resource type and not a specific instance Resource
 * resource = Resource.fromString("document");
 *
 * <p>boolean permitted = permit.check(user, "read", resource);
 *
 * <p>if (permitted) { System.out.println("User is authorized to read a document."); } else {
 * System.out.println("User is not authorized to read a document."); } ```
 */
public class Permit implements IEnforcerApi {
    static final Logger logger = LoggerFactory.getLogger(Permit.class);
    private static final AtomicBoolean WARNED = new AtomicBoolean();
    private final Enforcer enforcer;

    /**
     * Access the SDK configuration using this property. Once the SDK is initialized, the
     * configuration is read-only.
     *
     * <p>Usage example:
     *
     * <p>Permit permit = new Permit(config); String url = permit.config.getPdpAddress();
     */
    public final PermitConfig config;

    /**
     * Access the Permit REST API using this property.
     *
     * <p>Usage example:
     *
     * <p>Permit permit = new Permit(config); permit.api.roles.create(...);
     */
    public final ApiClient api;

    /**
     * Access the Permit Elements API using this property.
     *
     * <p>Usage example:
     *
     * <p>Permit permit = new Permit(config); permit.elements.loginAs(user, tenant);
     */
    public final ElementsApi elements;

    /**
     * Constructs a new instance of the {@code Permit} class with the specified configuration.
     *
     * @param config The configuration for the Permit SDK.
     */
    @SuppressWarnings("deprecation") // The constructors are deprecated for callers only.
    public Permit(PermitConfig config) {
        if (WARNED.compareAndSet(false, true)) {
            logger.warn(
                    "io.permit:permit-sdk-java 2.x will be deprecated when 3.0.0 ships. Version"
                            + " 3.0.0 is a new artifact, io.permit:permit-java, with the package"
                            + " io.permit.client.");
        }
        this.config = config;
        this.api = new ApiClient(this.config);
        this.elements = api.elements;
        this.enforcer = new Enforcer(this.config);

        if (this.config.isDebugMode()) {
            logger.info("Permit.io SDK initialized");
        }
    }

    /**
     * Checks if a user is authorized to perform an action on a resource within the specified
     * context.
     *
     * @param user The user object representing the user.
     * @param action The action to be performed on the resource.
     * @param resource The resource object representing the resource.
     * @param context The context object representing the context in which the action is performed.
     * @return {@code true} if the user is authorized, {@code false} otherwise.
     * @throws PermitApiError if an error occurs while sending the authorization request to the PDP.
     * @throws IOException if could not read the content of the returned http response.
     */
    @Override
    public boolean check(User user, String action, Resource resource, Context context)
            throws IOException, PermitApiError {
        return this.enforcer.check(user, action, resource, context);
    }

    /**
     * Checks if a user is authorized to perform an action on a resource without specifying a
     * context. An empty context will be used.
     *
     * @param user The user object representing the user.
     * @param action The action to be performed on the resource.
     * @param resource The resource object representing the resource.
     * @return {@code true} if the user is authorized, {@code false} otherwise.
     * @throws PermitApiError if an error occurs while sending the authorization request to the PDP.
     * @throws IOException if could not read the content of the returned http response.
     */
    @Override
    public boolean check(User user, String action, Resource resource)
            throws IOException, PermitApiError {
        return this.enforcer.check(user, action, resource);
    }

    @Override
    public boolean checkUrl(
            User user, String httpMethod, String url, String tenant, Context context)
            throws IOException, PermitApiError {
        return this.enforcer.checkUrl(user, httpMethod, url, tenant, context);
    }

    @Override
    public boolean checkUrl(User user, String httpMethod, String url, String tenant)
            throws IOException, PermitApiError {
        return this.enforcer.checkUrl(user, httpMethod, url, tenant);
    }

    @Override
    public boolean[] bulkCheck(List<CheckQuery> checks) throws IOException, PermitApiError {
        return this.enforcer.bulkCheck(checks);
    }

    @Override
    public List<TenantDetails> checkInAllTenants(
            User user, String action, Resource resource, Context context)
            throws IOException, PermitApiError {
        return this.enforcer.checkInAllTenants(user, action, resource, context);
    }

    @Override
    public List<TenantDetails> checkInAllTenants(User user, String action, Resource resource)
            throws IOException, PermitApiError {
        return this.enforcer.checkInAllTenants(user, action, resource);
    }

    @Override
    public UserPermissions getUserPermissions(GetUserPermissionsQuery input)
            throws IOException, PermitApiError {
        return this.enforcer.getUserPermissions(input);
    }

    /**
     * Asks OPA directly for the permissions of a user, without the PDP API.
     *
     * @deprecated Removed in 3.0. Use {@link #getUserPermissions}, which asks the PDP.
     */
    @Deprecated
    @Override
    public UserPermissions getUserPermissionsFromOPA(GetUserPermissionsQuery input)
            throws IOException, PermitApiError {
        return this.enforcer.getUserPermissionsFromOPA(input);
    }

    @Override
    public List<TenantDetails> getUserTenants(User user, Context context)
            throws IOException, PermitApiError {
        return this.enforcer.getUserTenants(user, context);
    }

    @Override
    public List<TenantDetails> getUserTenants(User user) throws IOException, PermitApiError {
        return this.enforcer.getUserTenants(user);
    }
}
