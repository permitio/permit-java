package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.TenantCreate;
import io.permit.client.model.TenantRead;
import io.permit.client.model.TenantUpdate;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserRead;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * The tenants of an environment, and the users that belong to them. A method takes a tenant or a
 * user by key or ID.
 *
 * <p>Get this service from {@link Permit#tenants()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/TenantsExample.java">TenantsExample</a>
 */
public final class TenantsService {
    private static final Route LIST =
            new Route("list_tenants", "GET", "/v2/facts/{proj_id}/{env_id}/tenants");
    private static final Route GET =
            new Route("get_tenant", "GET", "/v2/facts/{proj_id}/{env_id}/tenants/{tenant_id}");
    private static final Route CREATE =
            new Route("create_tenant", "POST", "/v2/facts/{proj_id}/{env_id}/tenants");
    private static final Route UPDATE =
            new Route("update_tenant", "PATCH", "/v2/facts/{proj_id}/{env_id}/tenants/{tenant_id}");
    private static final Route DELETE =
            new Route(
                    "delete_tenant", "DELETE", "/v2/facts/{proj_id}/{env_id}/tenants/{tenant_id}");
    private static final Route LIST_USERS =
            new Route(
                    "list_tenant_users",
                    "GET",
                    "/v2/facts/{proj_id}/{env_id}/tenants/{tenant_id}/users");
    private static final Route ADD_USER =
            new Route(
                    "add_user_to_tenant",
                    "POST",
                    "/v2/facts/{proj_id}/{env_id}/tenants/{tenant_id}/users");
    private static final Route REMOVE_USER =
            new Route(
                    "delete_tenant_user",
                    "DELETE",
                    "/v2/facts/{proj_id}/{env_id}/tenants/{tenant_id}/users/{user_id}");
    private static final Route BULK_CREATE =
            new Route("bulk_create_tenants", "POST", "/v2/facts/{proj_id}/{env_id}/bulk/tenants");
    private static final Route BULK_DELETE =
            new Route("bulk_delete_tenants", "DELETE", "/v2/facts/{proj_id}/{env_id}/bulk/tenants");

    private final Facts facts;

    TenantsService(Facts facts) {
        this.facts = facts;
    }

    /**
     * Returns a copy of this service for {@link #create}, for which the PDP container waits until
     * the change reaches it. The other methods of the copy throw {@link IllegalStateException}.
     * This service does not change.
     *
     * @param timeout the longest wait, which is added to the timeout of the call. Zero asks for no
     *     wait.
     * @return the copy
     * @throws IllegalArgumentException if the wait is negative
     * @throws IllegalStateException if the client was built without {@link
     *     Permit.Builder#factsViaPdp}
     */
    public TenantsService waitForSync(Duration timeout) {
        return new TenantsService(facts.waitForSync(new SyncWait(timeout, null)));
    }

    /**
     * Returns a copy of this service that waits, and sets what the PDP container does if the change
     * takes longer. See {@link #waitForSync(Duration)}.
     *
     * @param timeout the longest wait, which is added to the timeout of the call. Zero asks for no
     *     wait.
     * @param policy what the container does after the wait
     * @return the copy
     * @throws IllegalArgumentException if the wait is negative
     * @throws IllegalStateException if the client was built without {@link
     *     Permit.Builder#factsViaPdp}
     */
    public TenantsService waitForSync(Duration timeout, SyncPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return new TenantsService(facts.waitForSync(new SyncWait(timeout, policy)));
    }

    /**
     * Reads one page of the tenants.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<TenantRead> list(TenantListOptions options) {
        return facts.list(
                Call.inScope(LIST).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeTenantRead());
    }

    /**
     * Reads the first page of the tenants, as {@link #list(TenantListOptions)} does with the
     * default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<TenantRead> list() {
        return list(TenantListOptions.builder().build());
    }

    /**
     * Returns all tenants that match. Only reading them sends requests.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the tenants
     */
    public Paged<TenantRead> all(TenantListOptions options) {
        return facts.all(
                Call.inScope(LIST).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeTenantRead());
    }

    /**
     * Returns all tenants, as {@link #all(TenantListOptions)} does with the default options. Only
     * reading them sends requests.
     *
     * @return the tenants
     */
    public Paged<TenantRead> all() {
        return all(TenantListOptions.builder().build());
    }

    /**
     * Reads a tenant.
     *
     * @param tenant the key or ID of the tenant
     * @return the tenant
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such tenant
     * @throws PermitException if the call fails
     */
    public TenantRead get(String tenant) {
        return facts.call(Call.inScope(GET, tenant), ModelAccess.codecs().decodeTenantRead());
    }

    /**
     * Creates a tenant. This call can wait, see {@link #waitForSync(Duration)}.
     *
     * @param tenant the tenant to create
     * @return the tenant as the API stored it
     * @throws ConflictException if there is already a tenant with this key, even an identical one
     * @throws PermitException if the call fails
     */
    public TenantRead create(TenantCreate tenant) {
        String body = JsonOutput.write(tenant, ModelAccess.codecs().encodeTenantCreate());
        return facts.call(
                Call.inScope(CREATE).withBody(body), ModelAccess.codecs().decodeTenantRead());
    }

    /**
     * Changes a tenant. Fields that the update leaves out stay as they are, and each field that it
     * has replaces the whole old value.
     *
     * @param tenant the key or ID of the tenant
     * @param update the changes
     * @return the tenant after the change
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such tenant
     * @throws PermitException if the call fails
     */
    public TenantRead update(String tenant, TenantUpdate update) {
        String body = JsonOutput.write(update, ModelAccess.codecs().encodeTenantUpdate());
        return facts.call(
                Call.inScope(UPDATE, tenant).withBody(body),
                ModelAccess.codecs().decodeTenantRead());
    }

    /**
     * Deletes a tenant with all data that belongs to it.
     *
     * @param tenant the key or ID of the tenant
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such tenant, unless an earlier attempt of this call
     *     may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String tenant) {
        facts.run(Call.inScope(DELETE, tenant));
    }

    /**
     * Reads one page of the users of a tenant.
     *
     * @param tenant the key or ID of the tenant
     * @param options the filters, and which page to read
     * @return the page, without users if there is no such tenant
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<UserRead> listTenantUsers(String tenant, TenantUserListOptions options) {
        return facts.list(
                Call.inScope(LIST_USERS, tenant).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeUserRead());
    }

    /**
     * Reads the first page of the users of a tenant, as {@link #listTenantUsers(String,
     * TenantUserListOptions)} does with the default options.
     *
     * @param tenant the key or ID of the tenant
     * @return the page, without users if there is no such tenant
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws PermitException if the call fails
     */
    public Page<UserRead> listTenantUsers(String tenant) {
        return listTenantUsers(tenant, TenantUserListOptions.builder().build());
    }

    /**
     * Returns all users of a tenant that match. Only reading them sends requests.
     *
     * @param tenant the key or ID of the tenant
     * @param options the filters, the page to start at and the size of a page
     * @return the users, none if there is no such tenant
     */
    public Paged<UserRead> allTenantUsers(String tenant, TenantUserListOptions options) {
        return facts.all(
                Call.inScope(LIST_USERS, tenant).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeUserRead());
    }

    /**
     * Returns all users of a tenant, as {@link #allTenantUsers(String, TenantUserListOptions)} does
     * with the default options. Only reading them sends requests.
     *
     * @param tenant the key or ID of the tenant
     * @return the users, none if there is no such tenant
     */
    public Paged<UserRead> allTenantUsers(String tenant) {
        return allTenantUsers(tenant, TenantUserListOptions.builder().build());
    }

    /**
     * Creates a user and adds it to a tenant. A role assignment of the user applies in the tenant
     * that it names, which can be another one, and adds the user to that tenant too.
     *
     * <p>To add a user that exists already, assign it a role in the tenant with {@link
     * UsersService#assignRole}.
     *
     * @param tenant the key or ID of the tenant
     * @param user the user to create
     * @return the user as the API stored it
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws ConflictException if the environment already has a user with this key, in this tenant
     *     or not, or a role assignment names a resource instance that is in another tenant
     * @throws NotFoundException if there is no such tenant, or a role assignment names a role, a
     *     tenant or a resource that does not exist
     * @throws PermitException if the call fails
     */
    public UserRead addUser(String tenant, UserCreate user) {
        String body = JsonOutput.write(user, ModelAccess.codecs().encodeUserCreate());
        return facts.call(
                Call.inScope(ADD_USER, tenant).withBody(body),
                ModelAccess.codecs().decodeUserRead());
    }

    /**
     * Removes a user from a tenant, with the roles that the user has in it, also on its resource
     * instances. A user who then has no role or membership in any tenant is deleted from the
     * environment.
     *
     * @param tenant the key or ID of the tenant
     * @param user the key or ID of the user
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if the user has neither a role nor a membership in the tenant,
     *     unless an earlier attempt of this call may have removed them, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void removeUser(String tenant, String user) {
        facts.run(Call.inScope(REMOVE_USER, tenant, user));
    }

    /**
     * Creates tenants in one call. If the call fails with an error of the API, for example because
     * one tenant exists already, it creates none of them.
     *
     * @param tenants the tenants, at least one
     * @throws ConflictException if there is already a tenant with one of the keys
     * @throws ForbiddenException if there are more tenants than the API allows in one call, or the
     *     API key may not create tenants
     * @throws PermitException if the call fails
     */
    public void bulkCreate(List<TenantCreate> tenants) {
        String body =
                JsonOutput.write(tenants, ModelAccess.codecs().encodeTenantCreateBulkOperation());
        facts.run(Call.inScope(BULK_CREATE).withBody(body));
    }

    /**
     * Deletes tenants with all data that belongs to them. If one of them does not exist, the call
     * fails and deletes none, unlike {@link UsersService#bulkDelete}.
     *
     * <p>The client sends the request again after a server error or a lost reply. The call can then
     * throw {@link NotFoundException} although an earlier request deleted the tenants.
     *
     * @param tenants the keys or IDs of the tenants, at least one, each tenant once
     * @throws ForbiddenException if there are more tenants than the API allows in one call, or the
     *     API key may not delete tenants
     * @throws NotFoundException if one of the tenants does not exist
     * @throws PermitException if the call fails
     */
    public void bulkDelete(List<String> tenants) {
        String body =
                JsonOutput.write(tenants, ModelAccess.codecs().encodeTenantDeleteBulkOperation());
        facts.run(Call.inScope(BULK_DELETE).withBody(body));
    }
}
