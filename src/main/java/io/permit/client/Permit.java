package io.permit.client;

import io.permit.client.internal.Endpoint;
import io.permit.client.internal.HttpTransport;
import io.permit.client.internal.Secret;
import io.permit.client.internal.json.JsonValues;

import org.jspecify.annotations.Nullable;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import javax.net.ssl.SSLContext;

/**
 * The client for Permit.io. It is immutable and safe for concurrent use. Create one for the
 * application and keep it, because it holds the connections.
 *
 * <pre>{@code
 * try (Permit permit = Permit.builder().apiKey(key).pdpUrl("http://localhost:7766").build()) {
 *     Permit staging = permit.withScope("my-project", "staging");
 * }
 * }</pre>
 *
 * <p>{@link #withScope} and {@link #withTimeout} return clients that share the connections and the
 * API key of this one. Closing the client that {@link Builder#build()} returned closes the
 * connections, and ends the calls of every client that came from it. Closing a client that came
 * from another one ends only its own calls, and is optional.
 *
 * <p>A call to a closed client throws {@link IllegalStateException}. A call that a close interrupts
 * throws {@link PermitConnectionException}.
 */
public final class Permit implements AutoCloseable {
    private final HttpTransport transport;
    private final Settings settings;
    private final ScopeSource scope;
    private final Caller api;
    private final Caller pdp;
    private final Facts facts;
    private final Decisions decisions;

    private Permit(HttpTransport transport, Settings settings, ScopeSource scope) {
        this.transport = transport;
        this.settings = settings;
        this.scope = scope;
        this.api = new Caller(transport, settings.api(), settings.apiTimeout(), scope);
        this.pdp = new Caller(transport, settings.pdp(), settings.pdpTimeout(), scope);
        this.facts =
                settings.factsViaPdp()
                        ? Facts.throughPdp(
                                new Caller(transport, settings.pdp(), settings.apiTimeout(), scope),
                                settings.otherScope(),
                                settings.syncWait())
                        : Facts.toApi(api);
        this.decisions = new Decisions(pdp, settings.shared());
    }

    /**
     * The settings of a client.
     *
     * @param otherScope whether the scope comes from {@link #withScope} and not from the builder
     */
    private record Settings(
            Endpoint api,
            Endpoint pdp,
            Duration apiTimeout,
            Duration pdpTimeout,
            boolean factsViaPdp,
            boolean otherScope,
            @Nullable SyncWait syncWait,
            Decisions.Shared shared) {

        Settings withTimeout(Duration value) {
            return new Settings(api, pdp, value, value, factsViaPdp, otherScope, syncWait, shared);
        }

        Settings withOtherScope() {
            return new Settings(
                    api, pdp, apiTimeout, pdpTimeout, factsViaPdp, true, syncWait, shared);
        }
    }

    /**
     * Returns a builder.
     *
     * @return the builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns a client with the settings of the environment variables. This is {@code
     * builder().build()}.
     *
     * @return the client
     * @throws IllegalArgumentException if {@code PERMIT_API_KEY} is not set, or a variable is not
     *     valid
     */
    public static Permit fromEnv() {
        return builder().build();
    }

    /**
     * Returns the project and the environment that calls to the Permit API act on. Without {@link
     * Builder#scope} or {@link #withScope}, they are those of the API key, which the first call
     * that needs them looks up and the client then keeps. Call this at startup to check the key.
     *
     * @return the scope
     * @throws PermitException if the lookup fails
     */
    public Scope getScope() {
        transport.requireOpen();
        return scope.get(transport, settings.apiTimeout());
    }

    /**
     * Returns a client whose calls to the Permit API act on another project and environment. It
     * sends nothing, so it does not check that the API key can reach them.
     *
     * <p>The scope does not apply to the PDP. A PDP decides with the data of the environment that
     * its own API key belongs to. With {@link Builder#factsViaPdp}, it would also write and read
     * facts there, so the calls of the returned client for facts throw {@link
     * IllegalStateException}. Use a client without {@code factsViaPdp} for facts in another scope.
     *
     * @param project the key or ID of the project
     * @param environment the key or ID of the environment, or null for calls that act on a project
     * @return a client that shares the connections of this one
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws IllegalStateException if this client is closed
     */
    public Permit withScope(String project, @Nullable String environment) {
        return new Permit(
                transport.share(),
                settings.withOtherScope(),
                ScopeSource.of(settings.api(), project, environment));
    }

    /**
     * Returns a client with another timeout, for calls to the Permit API and to the PDP.
     *
     * @param timeout the longest time for a whole call, with its retries
     * @return a client that shares the connections and the scope of this one
     * @throws IllegalArgumentException if the timeout is not positive
     * @throws IllegalStateException if this client is closed
     */
    public Permit withTimeout(Duration timeout) {
        Duration checked = positive("timeout", timeout);
        return new Permit(transport.share(), settings.withTimeout(checked), scope);
    }

    /**
     * Returns whether a user may do an action on a resource.
     *
     * <pre>{@code
     * boolean allowed = permit.check(
     *         User.of("john@acme.com"), "read", Resource.of("document", "budget").inTenant("acme"));
     * }</pre>
     *
     * <p>False always means that the PDP denied the action. Every failure throws. To deny when the
     * PDP cannot answer, catch {@link PermitException}. The cloud PDP does not evaluate
     * attribute-based rules, and does not say so.
     *
     * @param user the user
     * @param action the key of the action
     * @param resource the object or the resource type
     * @return true if the PDP allows it, and false if it denies it
     * @throws IllegalArgumentException if the action is blank, or the resource has no tenant and
     *     the client has {@linkplain Builder#noDefaultTenant no default}
     * @throws UnexpectedResponseException if the reply is not a decision
     * @throws PermitException if the call fails for another reason
     */
    public boolean check(User user, String action, Resource resource) {
        return check(user, action, resource, Map.of());
    }

    /**
     * Returns whether a user may do an action on a resource, in a context.
     *
     * @param user the user
     * @param action the key of the action
     * @param resource the object or the resource type
     * @param context what the policy can read, merged with {@link Builder#context}
     * @return true if the PDP allows it, and false if it denies it
     * @throws IllegalArgumentException if the action is blank, JSON has no form for a value of the
     *     context, or the resource has no tenant and the client has {@linkplain
     *     Builder#noDefaultTenant no default}
     * @throws UnexpectedResponseException if the reply is not a decision
     * @throws PermitException if the call fails for another reason
     * @see #check(User, String, Resource)
     */
    public boolean check(
            User user,
            String action,
            Resource resource,
            Map<String, ? extends @Nullable Object> context) {
        return decisions.check(CheckRequest.of(user, action, resource).withContext(context));
    }

    /**
     * Makes several checks with one request.
     *
     * <p>The PDP limits the size of a request and the time for it. If a list is too long, the call
     * throws and returns no decision, so split a long list into several calls.
     *
     * @param checks the checks. Without any, the call sends nothing.
     * @return one decision for each check, in the same order. The list cannot be changed.
     * @throws IllegalArgumentException if the resource of a check has no tenant and the client has
     *     {@linkplain Builder#noDefaultTenant no default}. Then no check is made.
     * @throws UnexpectedResponseException if the reply does not have one decision for each check
     * @throws PermitException if the call fails for another reason
     */
    public List<Boolean> bulkCheck(List<CheckRequest> checks) {
        return decisions.bulkCheck(checks);
    }

    /**
     * Returns the objects that a user may do an action on. It makes one bulk check.
     *
     * <pre>{@code
     * List<Invoice> visible = permit.filterObjects(
     *         user, "read", invoices, invoice -> Resource.of("invoice", invoice.id()));
     * }</pre>
     *
     * <p>The PDP limits the size of a request and the time for it. If a list is too long, the call
     * throws and returns no object, so split a long list into several calls.
     *
     * @param <T> the type of an object
     * @param user the user
     * @param action the key of the action
     * @param objects the objects. Without any, the call sends nothing.
     * @param resourceOf returns the resource of an object
     * @return the allowed objects, in the same order. The list cannot be changed.
     * @throws IllegalArgumentException if the action is blank, or a resource has no tenant and the
     *     client has {@linkplain Builder#noDefaultTenant no default}
     * @throws UnexpectedResponseException if the reply does not have one decision for each object
     * @throws PermitException if the call fails for another reason
     */
    public <T> List<T> filterObjects(
            User user, String action, List<T> objects, Function<? super T, Resource> resourceOf) {
        return filterObjects(user, action, objects, resourceOf, Map.of());
    }

    /**
     * Returns the objects that a user may do an action on, in a context.
     *
     * @param <T> the type of an object
     * @param user the user
     * @param action the key of the action
     * @param objects the objects. Without any, the call sends nothing.
     * @param resourceOf returns the resource of an object
     * @param context what the policy can read, merged with {@link Builder#context}
     * @return the allowed objects, in the same order. The list cannot be changed.
     * @throws IllegalArgumentException if the action is blank, JSON has no form for a value of the
     *     context, or a resource has no tenant and the client has {@linkplain
     *     Builder#noDefaultTenant no default}
     * @throws UnexpectedResponseException if the reply does not have one decision for each object
     * @throws PermitException if the call fails for another reason
     */
    public <T> List<T> filterObjects(
            User user,
            String action,
            List<T> objects,
            Function<? super T, Resource> resourceOf,
            Map<String, ? extends @Nullable Object> context) {
        Objects.requireNonNull(user, "user");
        Arguments.notBlank("action", action);
        Map<String, @Nullable Object> copy = JsonValues.copyWithAnyNumber("context", context);
        return decisions.filterObjects(
                objects,
                object ->
                        CheckRequest.of(user, action, resourceOf.apply(object)).withContext(copy));
    }

    /**
     * Returns the tenants in which a user may do an action on a resource. The PDP decides for each
     * tenant, so the tenant of the resource does not matter. The list can have a tenant that the
     * object is not in, because the PDP does not compare it with that of the stored object.
     *
     * <p>Only the PDP container serves this call. The cloud PDP answers with status 404. {@link
     * #getUserPermissions} works with both.
     *
     * @param user the user
     * @param action the key of the action
     * @param resource the object or the resource type
     * @return the tenants that allow it, or an empty list. The list cannot be changed.
     * @throws IllegalArgumentException if the action is blank
     * @throws UnexpectedResponseException if the reply is not a list of decisions
     * @throws PermitException if the call fails for another reason
     */
    public List<TenantDetails> checkInAllTenants(User user, String action, Resource resource) {
        return checkInAllTenants(user, action, resource, Map.of());
    }

    /**
     * Returns the tenants in which a user may do an action on a resource, in a context. Only the
     * PDP container serves this call.
     *
     * @param user the user
     * @param action the key of the action
     * @param resource the object or the resource type
     * @param context what the policy can read, merged with {@link Builder#context}
     * @return the tenants that allow it, or an empty list. The list cannot be changed.
     * @throws IllegalArgumentException if the action is blank, or JSON has no form for a value of
     *     the context
     * @throws UnexpectedResponseException if the reply is not a list of decisions
     * @throws PermitException if the call fails for another reason
     * @see #checkInAllTenants(User, String, Resource)
     */
    public List<TenantDetails> checkInAllTenants(
            User user,
            String action,
            Resource resource,
            Map<String, ? extends @Nullable Object> context) {
        return decisions.checkInAllTenants(
                CheckRequest.of(user, action, resource).withContext(context));
    }

    /**
     * Returns whether a user may send an HTTP request to a URL. The URL mapping rules of the
     * environment decide which action and resource that is. The PDP denies a URL without a rule.
     *
     * <p>Only the PDP container serves this call. The cloud PDP answers with status 404.
     *
     * @param user the user
     * @param httpMethod the HTTP method, such as {@code GET}
     * @param url the URL, such as {@code https://app.example.com/documents/budget}
     * @param tenant the key of the tenant
     * @return true if the PDP allows it, and false if it denies it
     * @throws IllegalArgumentException if the method, the URL or the tenant is blank
     * @throws UnexpectedResponseException if the reply is not a decision
     * @throws PermitException if the call fails for another reason
     */
    public boolean checkUrl(User user, String httpMethod, String url, String tenant) {
        return checkUrl(user, httpMethod, url, tenant, Map.of());
    }

    /**
     * Returns whether a user may send an HTTP request to a URL, in a context. Only the PDP
     * container serves this call.
     *
     * @param user the user
     * @param httpMethod the HTTP method, such as {@code GET}
     * @param url the URL
     * @param tenant the key of the tenant
     * @param context what the policy can read, merged with {@link Builder#context}
     * @return true if the PDP allows it, and false if it denies it
     * @throws IllegalArgumentException if the method, the URL or the tenant is blank, or JSON has
     *     no form for a value of the context
     * @throws UnexpectedResponseException if the reply is not a decision
     * @throws PermitException if the call fails for another reason
     * @see #checkUrl(User, String, String, String)
     */
    public boolean checkUrl(
            User user,
            String httpMethod,
            String url,
            String tenant,
            Map<String, ? extends @Nullable Object> context) {
        return decisions.checkUrl(
                Objects.requireNonNull(user, "user"),
                httpMethod,
                url,
                tenant,
                JsonValues.copyWithAnyNumber("context", context));
    }

    /**
     * Returns the tenants in which a user has a role. The PDP leaves out a tenant in which the user
     * is a member without a role, and does not count roles on single objects.
     *
     * @param user the user
     * @return the tenants, or an empty list. The list cannot be changed.
     * @throws UnexpectedResponseException if the reply is not a list of tenants
     * @throws PermitException if the call fails for another reason
     */
    public List<TenantDetails> getUserTenants(User user) {
        return getUserTenants(user, Map.of());
    }

    /**
     * Returns the tenants in which a user has a role, in a context.
     *
     * @param user the user
     * @param context what the policy can read, merged with {@link Builder#context}
     * @return the tenants, or an empty list. The list cannot be changed.
     * @throws IllegalArgumentException if JSON has no form for a value of the context
     * @throws UnexpectedResponseException if the reply is not a list of tenants
     * @throws PermitException if the call fails for another reason
     * @see #getUserTenants(User)
     */
    public List<TenantDetails> getUserTenants(
            User user, Map<String, ? extends @Nullable Object> context) {
        return decisions.getUserTenants(
                Objects.requireNonNull(user, "user"),
                JsonValues.copyWithAnyNumber("context", context));
    }

    /**
     * Returns the permissions and roles of a user.
     *
     * <p>The PDP container includes what attribute-based rules allow only if the context has {@code
     * enable_abac_user_permissions} set to true, and only for the resource types of the query. Name
     * {@code __tenant} there too, to keep what the roles in tenants allow. The cloud PDP never
     * includes what attribute-based rules allow.
     *
     * <p>Your own policy code cannot read the context here. If it makes an attribute from the
     * context, a rule on that attribute can decide otherwise than in {@link #check}.
     *
     * @param query the user, and which tenants, objects and resource types to list
     * @return the permissions by object: {@code __tenant:acme} for a tenant, and {@code
     *     document:budget} for an object. It is empty if none is found, and cannot be changed.
     * @throws UnexpectedResponseException if the reply is not a map of permissions
     * @throws PermitException if the call fails for another reason
     */
    public Map<String, ObjectPermissions> getUserPermissions(UserPermissionsQuery query) {
        return decisions.getUserPermissions(query);
    }

    /**
     * Returns the users who may do an action on a resource.
     *
     * <p>The PDP container includes a user whom only an attribute-based rule allows if the context
     * has {@code enable_abac_authorized_users} set to true. The cloud PDP never includes such a
     * user.
     *
     * <p>Your own policy code cannot read the context here. If it makes an attribute from the
     * context, a rule on that attribute can decide otherwise than in {@link #check}.
     *
     * @param action the key of the action
     * @param resource the object or the resource type
     * @return the users, and what allows each of them
     * @throws IllegalArgumentException if the action is blank, or the resource has no tenant and
     *     the client has {@linkplain Builder#noDefaultTenant no default}
     * @throws UnexpectedResponseException if the reply is not a map of users
     * @throws PermitException if the call fails for another reason
     */
    public AuthorizedUsers getAuthorizedUsers(String action, Resource resource) {
        return getAuthorizedUsers(action, resource, Map.of());
    }

    /**
     * Returns the users who may do an action on a resource, in a context.
     *
     * @param action the key of the action
     * @param resource the object or the resource type
     * @param context what the policy can read, merged with {@link Builder#context}
     * @return the users, and what allows each of them
     * @throws IllegalArgumentException if the action is blank, JSON has no form for a value of the
     *     context, or the resource has no tenant and the client has {@linkplain
     *     Builder#noDefaultTenant no default}
     * @throws UnexpectedResponseException if the reply is not a map of users
     * @throws PermitException if the call fails for another reason
     * @see #getAuthorizedUsers(String, Resource)
     */
    public AuthorizedUsers getAuthorizedUsers(
            String action, Resource resource, Map<String, ? extends @Nullable Object> context) {
        return decisions.getAuthorizedUsers(
                action,
                Objects.requireNonNull(resource, "resource"),
                JsonValues.copyWithAnyNumber("context", context));
    }

    /**
     * Returns one page of the role assignments that the PDP container holds. They are not a
     * decision: use {@link #check} to allow something.
     *
     * <p>Only the PDP container serves this call. The cloud PDP answers with status 404.
     *
     * @param options which role assignments, and which page
     * @return the page. The container does not say how many role assignments there are.
     * @throws PermitException if the call fails
     */
    public Page<LocalRoleAssignment> getLocalRoleAssignments(
            LocalRoleAssignmentListOptions options) {
        return decisions.getLocalRoleAssignments(options);
    }

    /**
     * Returns the first page of the role assignments that the PDP container holds, as {@link
     * #getLocalRoleAssignments(LocalRoleAssignmentListOptions)} does with the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<LocalRoleAssignment> getLocalRoleAssignments() {
        return getLocalRoleAssignments(LocalRoleAssignmentListOptions.builder().build());
    }

    /**
     * Returns all role assignments that the PDP container holds, from the page of the options on.
     * Only reading them sends requests. Only the PDP container serves this call.
     *
     * @param options which role assignments, and the first page
     * @return the role assignments
     * @see #getLocalRoleAssignments
     */
    public Paged<LocalRoleAssignment> getAllLocalRoleAssignments(
            LocalRoleAssignmentListOptions options) {
        return decisions.getAllLocalRoleAssignments(options);
    }

    /**
     * Returns all role assignments that the PDP container holds, as {@link
     * #getAllLocalRoleAssignments(LocalRoleAssignmentListOptions)} does with the default options.
     * Only reading them sends requests.
     *
     * @return the role assignments
     */
    public Paged<LocalRoleAssignment> getAllLocalRoleAssignments() {
        return getAllLocalRoleAssignments(LocalRoleAssignmentListOptions.builder().build());
    }

    /**
     * Returns the service for API keys.
     *
     * @return the service
     */
    public ApiKeysService apiKeys() {
        return new ApiKeysService(api);
    }

    /**
     * Returns the requests of users for access.
     *
     * @return the service
     */
    public AccessRequestsService accessRequests() {
        return new AccessRequestsService(api);
    }

    /**
     * Returns the service for the audit logs, which record the decisions of the PDPs.
     *
     * @return the service
     */
    public AuditLogsService auditLogs() {
        return new AuditLogsService(api);
    }

    /**
     * Returns the AuthZEN Authorization API of the PDP.
     *
     * @return the service
     */
    public AuthZenService authZen() {
        return new AuthZenService(pdp, settings.shared());
    }

    /**
     * Returns the service for the rules that give user sets permissions on resource sets.
     *
     * @return the service
     */
    public ConditionSetRulesService conditionSetRules() {
        return new ConditionSetRulesService(api);
    }

    /**
     * Returns the service for condition sets, which are user sets and resource sets.
     *
     * @return the service
     */
    public ConditionSetsService conditionSets() {
        return new ConditionSetsService(api);
    }

    /**
     * Returns Permit Elements: logins and the calls of a logged-in user.
     *
     * @return the service
     */
    public ElementsService elements() {
        return new ElementsService(api);
    }

    /**
     * Returns the configurations of Permit Elements.
     *
     * @return the service
     */
    public ElementsConfigsService elementsConfigs() {
        return new ElementsConfigsService(api);
    }

    /**
     * Returns the service for the environments of a project.
     *
     * @return the service
     */
    public EnvironmentsService environments() {
        return new EnvironmentsService(api);
    }

    /**
     * Returns the service for groups of users.
     *
     * @return the service
     */
    public GroupsService groups() {
        return new GroupsService(api);
    }

    /**
     * Returns the service for the configurations of the PDPs, and to refresh the data of PDPs.
     *
     * @return the service
     */
    public PdpsService pdps() {
        return new PdpsService(api);
    }

    /**
     * Returns the service for policy guards, which lock permissions in several projects.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @return the service
     */
    public PolicyGuardsService policyGuards() {
        return new PolicyGuardsService(api);
    }

    /**
     * Returns the service for projects.
     *
     * @return the service
     */
    public ProjectsService projects() {
        return new ProjectsService(api);
    }

    /**
     * Returns the service for the configurations of the Permit proxy.
     *
     * @return the service
     */
    public ProxyConfigsService proxyConfigs() {
        return new ProxyConfigsService(api);
    }

    /**
     * Returns the service for relationship tuples, which connect resource instances.
     *
     * @return the service
     */
    public RelationshipTuplesService relationshipTuples() {
        return new RelationshipTuplesService(facts);
    }

    /**
     * Returns the service for the action groups of a resource.
     *
     * @return the service
     */
    public ResourceActionGroupsService resourceActionGroups() {
        return new ResourceActionGroupsService(api);
    }

    /**
     * Returns the service for the actions of a resource.
     *
     * @return the service
     */
    public ResourceActionsService resourceActions() {
        return new ResourceActionsService(api);
    }

    /**
     * Returns the service for the attributes of a resource.
     *
     * @return the service
     */
    public ResourceAttributesService resourceAttributes() {
        return new ResourceAttributesService(api);
    }

    /**
     * Returns the service for resource instances, which are the objects to protect.
     *
     * @return the service
     */
    public ResourceInstancesService resourceInstances() {
        return new ResourceInstancesService(facts);
    }

    /**
     * Returns the service for the relations between resources.
     *
     * @return the service
     */
    public ResourceRelationsService resourceRelations() {
        return new ResourceRelationsService(api);
    }

    /**
     * Returns the service for the roles of a resource and their derivations.
     *
     * @return the service
     */
    public ResourceRolesService resourceRoles() {
        return new ResourceRolesService(api);
    }

    /**
     * Returns the service for resources, which are the types of objects to protect.
     *
     * @return the service
     */
    public ResourcesService resources() {
        return new ResourcesService(api);
    }

    /**
     * Returns the service for role assignments, which give users their roles.
     *
     * @return the service
     */
    public RoleAssignmentsService roleAssignments() {
        return new RoleAssignmentsService(facts);
    }

    /**
     * Returns the service for tenant roles.
     *
     * @return the service
     */
    public RolesService roles() {
        return new RolesService(api);
    }

    /**
     * Returns the service for tenants and the users in them.
     *
     * @return the service
     */
    public TenantsService tenants() {
        return new TenantsService(facts);
    }

    /**
     * Returns the service for the attributes that users can have.
     *
     * @return the service
     */
    public UserAttributesService userAttributes() {
        return new UserAttributesService(api);
    }

    /**
     * Returns the service for user invites.
     *
     * @return the service
     */
    public UserInvitesService userInvites() {
        return new UserInvitesService(api);
    }

    /**
     * Returns the service for users.
     *
     * @return the service
     */
    public UsersService users() {
        return new UsersService(facts, api);
    }

    /** Sends calls to the Permit API. */
    Caller api() {
        return api;
    }

    /** Sends calls to the PDP. */
    Caller pdp() {
        return pdp;
    }

    /** Sends calls of the facts API, to the Permit API or through the PDP. */
    Facts facts() {
        return facts;
    }

    /**
     * Ends the calls in progress. For the client that {@link Builder#build()} returned, this also
     * closes the connections, unless the application supplied the HTTP client. Closing again does
     * nothing.
     */
    @Override
    public void close() {
        transport.close();
    }

    @Override
    public String toString() {
        return "Permit[" + settings.api() + ", " + settings.pdp() + "]";
    }

    private static Duration positive(String setting, Duration value) {
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException(setting + " is not positive");
        }
        return value;
    }

    /**
     * Builds a client. {@link #build()} reads a setting that is not set here from its environment
     * variable, if there is one, and then uses the default. An empty variable counts as not set.
     */
    public static final class Builder {
        private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

        private Function<String, @Nullable String> environment = System::getenv;
        private @Nullable String apiKey;
        private @Nullable String apiUrl;
        private @Nullable String pdpUrl;
        private Duration timeout = DEFAULT_TIMEOUT;
        private @Nullable Duration apiTimeout;
        private @Nullable Duration pdpTimeout;
        private RetryPolicy retry = RetryPolicy.DEFAULT;
        private @Nullable String project;
        private @Nullable String scopeEnvironment;
        private boolean factsViaPdp;
        private @Nullable SyncWait syncWait;
        private @Nullable String defaultTenant = "default";
        private Map<String, @Nullable Object> context = Map.of();
        private @Nullable HttpClient httpClient;
        private @Nullable SSLContext sslContext;
        private System.@Nullable Logger logger;

        private Builder() {}

        /** Replaces the environment variables, for tests. */
        Builder environment(Function<String, @Nullable String> value) {
            environment = value;
            return this;
        }

        /**
         * Sets the API key. The variable is {@code PERMIT_API_KEY}, and there is no default.
         *
         * @param value the API key
         * @return this builder
         */
        public Builder apiKey(String value) {
            apiKey = Objects.requireNonNull(value, "apiKey");
            return this;
        }

        /**
         * Sets the URL of the Permit API. The variable is {@code PERMIT_API_URL}, and the default
         * is {@code https://api.permit.io}.
         *
         * @param value a URL with http or https and a host. It can have a path, and no user name,
         *     query or fragment.
         * @return this builder
         */
        public Builder apiUrl(String value) {
            apiUrl = Objects.requireNonNull(value, "apiUrl");
            return this;
        }

        /**
         * Sets the URL of the PDP, which makes the decisions. The variable is {@code
         * PERMIT_PDP_URL}, and the default is {@code http://localhost:7766}.
         *
         * @param value a URL with http or https and a host. It can have a path, and no user name,
         *     query or fragment.
         * @return this builder
         */
        public Builder pdpUrl(String value) {
            pdpUrl = Objects.requireNonNull(value, "pdpUrl");
            return this;
        }

        /**
         * Sets the longest time for a whole call: connecting, every attempt, the waits between them
         * and reading the reply. The default is 30 seconds.
         *
         * @param value the timeout of calls to the Permit API and to the PDP
         * @return this builder
         * @throws IllegalArgumentException if the timeout is not positive
         */
        public Builder timeout(Duration value) {
            timeout = positive("timeout", value);
            return this;
        }

        /**
         * Sets the timeout of calls to the Permit API, in place of {@link #timeout}.
         *
         * @param value the timeout
         * @return this builder
         * @throws IllegalArgumentException if the timeout is not positive
         */
        public Builder apiTimeout(Duration value) {
            apiTimeout = positive("apiTimeout", value);
            return this;
        }

        /**
         * Sets the timeout of calls to the PDP, in place of {@link #timeout}.
         *
         * @param value the timeout
         * @return this builder
         * @throws IllegalArgumentException if the timeout is not positive
         */
        public Builder pdpTimeout(Duration value) {
            pdpTimeout = positive("pdpTimeout", value);
            return this;
        }

        /**
         * Sets how often a call sends its request again. The default is up to 3 times, with waits
         * of up to 5 seconds.
         *
         * @param value the policy
         * @return this builder
         */
        public Builder retry(RetryPolicy value) {
            retry = Objects.requireNonNull(value, "retry");
            return this;
        }

        /**
         * Sets the project and the environment that calls to the Permit API act on. Without this,
         * the client uses those of the API key. See {@link Permit#withScope}.
         *
         * @param projectKey the key or ID of the project
         * @param environmentKey the key or ID of the environment, or null for calls that act on a
         *     project
         * @return this builder
         */
        public Builder scope(String projectKey, @Nullable String environmentKey) {
            project = Objects.requireNonNull(projectKey, "project");
            scopeEnvironment = environmentKey;
            return this;
        }

        /**
         * Sets whether facts go through the PDP: users, tenants, role assignments, resource
         * instances and relationship tuples. The PDP sends each call on to the Permit API, and can
         * hold its answer to a write until the change reaches it. See {@link #waitForSync}. The
         * default is false.
         *
         * <p>Only the PDP container serves these calls, and the cloud PDP does not. The container
         * uses the environment of its own API key, so {@link #scope} does not apply to facts and
         * should name that environment. On a client from {@link Permit#withScope}, calls for facts
         * throw {@link IllegalStateException}. The timeout is that of calls to the Permit API. A
         * container before version 0.9.17 uses only the last value of a filter with several values.
         *
         * <p>Calls for facts then also refuse a key that holds a backslash, {@code ?}, {@code #}, a
         * control character or a percent escape such as {@code %20}, or that ends with a semicolon.
         * The keys of {@link #scope} and {@link Permit#withScope} always follow this rule.
         *
         * <p>The writes that the container can wait for reach this container, and others with the
         * same PDP configuration. Except for the removal of a role, Permit does not send them to
         * PDPs of the environment with another configuration, which can use the old data until they
         * read all their data again. If you have such PDPs, leave this off.
         *
         * @param value whether facts go through the PDP
         * @return this builder
         */
        public Builder factsViaPdp(boolean value) {
            factsViaPdp = value;
            return this;
        }

        /**
         * Sets how long the PDP container waits for a change to reach it before it answers a write,
         * so that a check right after the write sees the change. Needs {@link #factsViaPdp}.
         * Without this, the container waits as long as its own settings say, by default 10 seconds.
         * If the change takes longer, the container also does what its settings say. By default
         * that is {@link SyncPolicy#IGNORE}, so the call returns as if the change was there. To get
         * an exception, use {@link #waitForSync(Duration, SyncPolicy)}.
         *
         * <p>The container waits for these writes: to create, update, or sync a user, to assign or
         * unassign a role, to create a tenant, to create or update a resource instance, and to
         * create a relationship tuple. The other calls ignore this setting. For a user with role
         * assignments, the container waits for the user, and a role can come later. Assign it by
         * itself to wait for it. The wait is added to the timeout of the call. By default, the
         * container ends a call with status 502 after 60 seconds, even if Permit made the change.
         *
         * @param value the longest wait. Zero asks for no wait.
         * @return this builder
         * @throws IllegalArgumentException if the wait is negative
         */
        public Builder waitForSync(Duration value) {
            syncWait = new SyncWait(value, null);
            return this;
        }

        /**
         * Sets how long the PDP container waits for a change to reach it, and what it does if that
         * takes longer. See {@link #waitForSync(Duration)}.
         *
         * @param value the longest wait. Zero asks for no wait.
         * @param policy what the container does after the wait
         * @return this builder
         * @throws IllegalArgumentException if the wait is negative
         */
        public Builder waitForSync(Duration value, SyncPolicy policy) {
            syncWait = new SyncWait(value, Objects.requireNonNull(policy, "policy"));
            return this;
        }

        /**
         * Sets the tenant of a resource that names none. The default is {@code default}, the key of
         * the tenant that each environment starts with. This replaces {@link #noDefaultTenant}.
         *
         * @param tenant the key of the tenant
         * @return this builder
         * @throws IllegalArgumentException if the key is blank
         */
        public Builder defaultTenant(String tenant) {
            defaultTenant = Arguments.notBlank("defaultTenant", tenant);
            return this;
        }

        /**
         * Makes each resource name its tenant with {@link Resource#inTenant}. Without a tenant,
         * these calls then throw {@link IllegalArgumentException} and send nothing: {@link
         * Permit#check}, {@link Permit#bulkCheck}, {@link Permit#filterObjects} and {@link
         * Permit#getAuthorizedUsers}. This replaces {@link #defaultTenant}.
         *
         * <p>{@link Permit#checkInAllTenants} needs no tenant. The AuthZEN calls never use a
         * default tenant, so this does not change them: an evaluation without a tenant is still
         * sent, and the cloud PDP decides it in the tenant {@code default}.
         *
         * @return this builder
         */
        public Builder noDefaultTenant() {
            defaultTenant = null;
            return this;
        }

        /**
         * Sets a context that every decision sends to the policy. A call can add its own, which is
         * merged with this one: the call wins for a name that both have, and two maps under one
         * name are merged in the same way.
         *
         * @param values the context: texts, numbers, booleans, lists, maps and null. Send a long ID
         *     as text, as {@link User#withAttribute} says.
         * @return this builder
         * @throws IllegalArgumentException if JSON has no form for a value
         */
        public Builder context(Map<String, ? extends @Nullable Object> values) {
            context = JsonValues.copyWithAnyNumber("context", values);
            return this;
        }

        /**
         * Sets the HTTP client to send requests with, for example one with a proxy of its own. The
         * Permit client never closes it. Without this, the client creates its own, which uses the
         * proxy settings of the JVM. The Permit client sends its requests with HTTP/1.1, whatever
         * version this client prefers.
         *
         * <p>It sends the calls to the Permit API and to the PDP. If it has a proxy, the checks go
         * through it too, also to a PDP on {@code localhost}.
         *
         * <p>A proxy that needs a password needs a client with an authenticator, and Java 24 or
         * later. On an earlier Java such a client would not send the API key, so {@link #build()}
         * throws {@link IllegalArgumentException}. Use Java 25 there, or a proxy that needs no
         * password.
         *
         * @param value the client, which must not follow redirects. That is the default of the JDK.
         * @return this builder
         */
        public Builder httpClient(HttpClient value) {
            httpClient = Objects.requireNonNull(value, "httpClient");
            return this;
        }

        /**
         * Sets the TLS settings, for example to trust a private certificate authority in front of a
         * PDP. With {@link #httpClient}, set them on that client instead.
         *
         * @param value the TLS settings
         * @return this builder
         */
        public Builder sslContext(SSLContext value) {
            sslContext = Objects.requireNonNull(value, "sslContext");
            return this;
        }

        /**
         * Sets where the client logs. The default is the {@link System.Logger} with the name {@code
         * io.permit.client}. The client writes a line at the debug level for each attempt, with the
         * operation, the status and the duration, and never with keys, headers or bodies. It warns
         * about an API URL without TLS, and about facts that go to the cloud PDP.
         *
         * @param value the logger
         * @return this builder
         */
        public Builder logger(System.Logger value) {
            logger = Objects.requireNonNull(value, "logger");
            return this;
        }

        /**
         * Creates the client. This sends nothing.
         *
         * @return the client, which the application closes when it ends
         * @throws IllegalArgumentException if there is no API key, or a setting is not valid. The
         *     message names the setting and never holds the API key.
         */
        public Permit build() {
            Setting key = setting("apiKey", apiKey, "PERMIT_API_KEY", "");
            if (key.value().isEmpty() && apiKey == null) {
                throw new IllegalArgumentException(
                        "There is no API key. Set apiKey on the builder, or PERMIT_API_KEY");
            }
            Secret secret = Secret.of(key.name(), key.value());
            Setting url = setting("apiUrl", apiUrl, "PERMIT_API_URL", "https://api.permit.io");
            Endpoint apiEndpoint = Endpoint.api(url.name(), url.value(), secret);
            url = setting("pdpUrl", pdpUrl, "PERMIT_PDP_URL", "http://localhost:7766");
            Endpoint pdpEndpoint = Endpoint.pdp(url.name(), url.value(), secret);
            ScopeSource source =
                    project == null
                            ? ScopeSource.ofKey(apiEndpoint)
                            : ScopeSource.of(apiEndpoint, project, scopeEnvironment);
            if (syncWait != null && !factsViaPdp) {
                throw new IllegalArgumentException(
                        "waitForSync needs factsViaPdp, because only the PDP container waits");
            }
            Settings settings =
                    new Settings(
                            apiEndpoint,
                            pdpEndpoint,
                            Objects.requireNonNullElse(apiTimeout, timeout),
                            Objects.requireNonNullElse(pdpTimeout, timeout),
                            factsViaPdp,
                            false,
                            syncWait,
                            new Decisions.Shared(defaultTenant, context));
            System.Logger log =
                    logger == null ? System.getLogger(Permit.class.getPackageName()) : logger;
            HttpTransport transport = transport(log);
            if (apiEndpoint.sendsKeyInClear()) {
                log.log(
                        System.Logger.Level.WARNING,
                        "The API URL {0} uses http, so the API key is sent without encryption",
                        apiEndpoint.redactor().clean(apiEndpoint.address()));
            }
            if (factsViaPdp && pdpEndpoint.isCloudPdp()) {
                log.log(
                        System.Logger.Level.WARNING,
                        "Facts go through the PDP, and the cloud PDP does not serve them. Use the"
                                + " URL of a PDP container");
            }
            return new Permit(transport, settings, source);
        }

        private HttpTransport transport(System.Logger log) {
            if (httpClient == null) return HttpTransport.create(retry.toRetries(), log, sslContext);
            if (sslContext != null) {
                throw new IllegalArgumentException(
                        "Set either httpClient or sslContext. The HTTP client has its own TLS"
                                + " settings");
            }
            return HttpTransport.using(retry.toRetries(), log, httpClient);
        }

        private record Setting(String name, String value) {}

        private Setting setting(
                String name, @Nullable String value, String variable, String defaultValue) {
            if (value != null) return new Setting(name, value);
            String fromEnvironment = environment.apply(variable);
            return fromEnvironment == null || fromEnvironment.isEmpty()
                    ? new Setting(name, defaultValue)
                    : new Setting(variable, fromEnvironment);
        }
    }
}
