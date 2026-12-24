package io.permit.sdk.api;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParseException;

import io.permit.sdk.Permit;
import io.permit.sdk.PermitConfig;
import io.permit.sdk.PermitContext;
import io.permit.sdk.WireServer;
import io.permit.sdk.enforcement.User;
import io.permit.sdk.openapi.models.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@SuppressWarnings("deprecation") // Covers every keyed method, including those that 3.0 removes.
class PathKeysTest {
    private static final String SCHEMA = "/v2/schema/project/env";
    private static final String FACTS = "/v2/facts/project/env";
    private static final String PAGE = "?page=1&per_page=100";

    /** Keys and how each is sent as one path segment. */
    private static final Map<String, String> ENCODED = new LinkedHashMap<>();

    static {
        ENCODED.put("alice", "alice");
        ENCODED.put("alice@example.com", "alice@example.com");
        ENCODED.put("document:plan", "document:plan");
        ENCODED.put("a..b", "a..b");
        ENCODED.put("...", "...");
        ENCODED.put("a b", "a%20b");
        ENCODED.put(" ", "%20");
        ENCODED.put("100%", "100%25");
        ENCODED.put("\u00e9\u4e2d", "%C3%A9%E4%B8%AD");
        ENCODED.put("a\\b", "a%5Cb");
        ENCODED.put("a?b=c", "a%3Fb=c");
        ENCODED.put("a#b", "a%23b");
        ENCODED.put("a;b", "a;b");
        ENCODED.put("alice;", "alice;");
        ENCODED.put("a\nb", "a%0Ab");
        // A key is encoded as it is, so one that is already encoded is encoded again.
        ENCODED.put("a%2Fb", "a%252Fb");
        ENCODED.put("%2e%2e", "%252e%252e");
    }

    private static final List<String> REFUSED =
            Arrays.asList(null, "", ".", "..", "/", "a/b", "/a", "a/", "a/../b", "a\\..\\b");

    /** Keys that are refused when facts are proxied through the PDP. */
    private static final Set<String> REFUSED_WHEN_PROXIED =
            Set.of("a\\b", "a?b=c", "a#b", "a\nb", "a%2Fb", "%2e%2e", "alice;");

    private interface Call {
        void send(ApiClient api, String[] keys) throws Exception;
    }

    /** A keyed method. The target has {@code {0}} and {@code {1}} in place of its keys. */
    private record Route(String name, String method, String target, Call call) {
        int keys() {
            return target.contains("{1}") ? 2 : 1;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static Route route(String name, String method, String target, Call call) {
        return new Route(name, method, target, call);
    }

    private static List<Route> factsRoutes() {
        String user = FACTS + "/users/{0}";
        String tenant = FACTS + "/tenants/{0}";
        String instance = FACTS + "/resource_instances/{0}";
        return List.of(
                route("users.get", "GET", user, (api, k) -> api.users.get(k[0])),
                route("users.getByKey", "GET", user, (api, k) -> api.users.getByKey(k[0])),
                route(
                        "users.update",
                        "PATCH",
                        user,
                        (api, k) -> api.users.update(k[0], new UserUpdate())),
                route("users.sync", "PUT", user, (api, k) -> api.users.sync(new UserCreate(k[0]))),
                route("users.sync", "PUT", user, (api, k) -> api.users.sync(User.fromString(k[0]))),
                route("users.delete", "DELETE", user, (api, k) -> api.users.delete(k[0])),
                route(
                        "users.assignRole",
                        "POST",
                        user + "/roles",
                        (api, k) -> api.users.assignRole(k[0], "role", "tenant")),
                route(
                        "users.unassignRole",
                        "DELETE",
                        user + "/roles",
                        (api, k) -> api.users.unassignRole(k[0], "role", "tenant")),
                route("tenants.get", "GET", tenant, (api, k) -> api.tenants.get(k[0])),
                route("tenants.getByKey", "GET", tenant, (api, k) -> api.tenants.getByKey(k[0])),
                route(
                        "tenants.listTenantUsers",
                        "GET",
                        tenant + "/users" + PAGE,
                        (api, k) -> api.tenants.listTenantUsers(k[0])),
                route(
                        "tenants.update",
                        "PATCH",
                        tenant,
                        (api, k) -> api.tenants.update(k[0], new TenantUpdate())),
                route("tenants.delete", "DELETE", tenant, (api, k) -> api.tenants.delete(k[0])),
                route(
                        "resourceInstances.get",
                        "GET",
                        instance,
                        (api, k) -> api.resourceInstances.get(k[0])),
                route(
                        "resourceInstances.getByKey",
                        "GET",
                        instance,
                        (api, k) -> api.resourceInstances.getByKey(k[0])),
                route(
                        "resourceInstances.update",
                        "PATCH",
                        instance,
                        (api, k) ->
                                api.resourceInstances.update(k[0], new ResourceInstanceUpdate())),
                route(
                        "resourceInstances.delete",
                        "DELETE",
                        instance,
                        (api, k) -> api.resourceInstances.delete(k[0])));
    }

    private static List<Route> schemaRoutes() {
        List<Route> routes = new ArrayList<>();
        ArrayList<String> permissions = new ArrayList<>(List.of("document:read"));

        String project = "/v2/projects/{0}";
        routes.add(route("projects.get", "GET", project, (api, k) -> api.projects.get(k[0])));
        routes.add(
                route(
                        "projects.getByKey",
                        "GET",
                        project,
                        (api, k) -> api.projects.getByKey(k[0])));
        routes.add(
                route(
                        "projects.update",
                        "PATCH",
                        project,
                        (api, k) -> api.projects.update(k[0], new ProjectUpdate())));
        routes.add(
                route("projects.delete", "DELETE", project, (api, k) -> api.projects.delete(k[0])));

        String envs = project + "/envs";
        String env = envs + "/{1}";
        routes.add(
                route(
                        "environments.list",
                        "GET",
                        envs + PAGE,
                        (api, k) -> api.environments.list(k[0])));
        routes.add(
                route(
                        "environments.create",
                        "POST",
                        envs,
                        (api, k) -> api.environments.create(k[0], null)));
        routes.add(
                route(
                        "environments.get",
                        "GET",
                        env,
                        (api, k) -> api.environments.get(k[0], k[1])));
        routes.add(
                route(
                        "environments.getByKey",
                        "GET",
                        env,
                        (api, k) -> api.environments.getByKey(k[0], k[1])));
        routes.add(
                route(
                        "environments.update",
                        "PATCH",
                        env,
                        (api, k) -> api.environments.update(k[0], k[1], null)));
        routes.add(
                route(
                        "environments.copy",
                        "POST",
                        env + "/copy",
                        (api, k) -> api.environments.copy(k[0], k[1], null)));
        routes.add(
                route(
                        "environments.delete",
                        "DELETE",
                        env,
                        (api, k) -> api.environments.delete(k[0], k[1])));

        String resource = SCHEMA + "/resources/{0}";
        routes.add(route("resources.get", "GET", resource, (api, k) -> api.resources.get(k[0])));
        routes.add(
                route(
                        "resources.getByKey",
                        "GET",
                        resource,
                        (api, k) -> api.resources.getByKey(k[0])));
        routes.add(
                route(
                        "resources.replace",
                        "PUT",
                        resource,
                        (api, k) -> api.resources.replace(k[0], null)));
        routes.add(
                route(
                        "resources.update",
                        "PATCH",
                        resource,
                        (api, k) -> api.resources.update(k[0], null)));
        routes.add(
                route(
                        "resources.delete",
                        "DELETE",
                        resource,
                        (api, k) -> api.resources.delete(k[0])));

        addNested(routes, "resourceActions", "actions");
        addNested(routes, "resourceActionGroups", "action_groups");
        addNested(routes, "resourceAttributes", "attributes");
        addNested(routes, "resourceRoles", "roles");
        addNested(routes, "resourceRelations", "relations");
        String nestedRole = resource + "/roles/{1}";
        routes.add(
                route(
                        "resourceRoles.assignPermissions",
                        "POST",
                        nestedRole + "/permissions",
                        (api, k) -> api.resourceRoles.assignPermissions(k[0], k[1], permissions)));
        routes.add(
                route(
                        "resourceRoles.removePermissions",
                        "DELETE",
                        nestedRole + "/permissions",
                        (api, k) -> api.resourceRoles.removePermissions(k[0], k[1], permissions)));
        routes.add(
                route(
                        "resourceRoles.createRoleDerivation",
                        "POST",
                        nestedRole + "/implicit_grants",
                        (api, k) -> api.resourceRoles.createRoleDerivation(k[0], k[1], null)));
        routes.add(
                route(
                        "resourceRoles.deleteRoleDerivation",
                        "DELETE",
                        nestedRole + "/implicit_grants",
                        (api, k) -> api.resourceRoles.deleteRoleDerivation(k[0], k[1], null)));
        routes.add(
                route(
                        "resourceRoles.updateRoleDerivationConditions",
                        "PUT",
                        nestedRole + "/implicit_grants/conditions",
                        (api, k) ->
                                api.resourceRoles.updateRoleDerivationConditions(
                                        k[0], k[1], null)));

        String role = SCHEMA + "/roles/{0}";
        routes.add(route("roles.get", "GET", role, (api, k) -> api.roles.get(k[0])));
        routes.add(route("roles.getByKey", "GET", role, (api, k) -> api.roles.getByKey(k[0])));
        routes.add(route("roles.update", "PATCH", role, (api, k) -> api.roles.update(k[0], null)));
        routes.add(route("roles.delete", "DELETE", role, (api, k) -> api.roles.delete(k[0])));
        routes.add(
                route(
                        "roles.assignPermissions",
                        "POST",
                        role + "/permissions",
                        (api, k) -> api.roles.assignPermissions(k[0], permissions)));
        routes.add(
                route(
                        "roles.removePermissions",
                        "DELETE",
                        role + "/permissions",
                        (api, k) -> api.roles.removePermissions(k[0], permissions)));

        String set = SCHEMA + "/condition_sets/{0}";
        routes.add(route("conditionSets.get", "GET", set, (api, k) -> api.conditionSets.get(k[0])));
        routes.add(
                route(
                        "conditionSets.getByKey",
                        "GET",
                        set,
                        (api, k) -> api.conditionSets.getByKey(k[0])));
        routes.add(
                route(
                        "conditionSets.update",
                        "PATCH",
                        set,
                        (api, k) -> api.conditionSets.update(k[0], null)));
        routes.add(
                route(
                        "conditionSets.delete",
                        "DELETE",
                        set,
                        (api, k) -> api.conditionSets.delete(k[0])));

        String group = SCHEMA + "/groups/{0}";
        routes.add(route("groups.get", "GET", group, (api, k) -> api.groups.get(k[0])));
        routes.add(route("groups.getByKey", "GET", group, (api, k) -> api.groups.getByKey(k[0])));
        routes.add(route("groups.delete", "DELETE", group, (api, k) -> api.groups.delete(k[0])));
        routes.add(
                route(
                        "groups.assignRoleToGroup",
                        "POST",
                        group + "/roles",
                        (api, k) -> api.groups.assignRoleToGroup(k[0], null)));
        routes.add(
                route(
                        "groups.removeRoleFromGroup",
                        "DELETE",
                        group + "/roles",
                        (api, k) -> api.groups.removeRoleFromGroup(k[0], null)));
        routes.add(
                route(
                        "groups.assignUserToGroup",
                        "PUT",
                        group + "/users/{1}",
                        (api, k) -> api.groups.assignUserToGroup(k[1], k[0], "tenant")));
        routes.add(
                route(
                        "groups.removeUserFromGroup",
                        "DELETE",
                        group + "/users/{1}",
                        (api, k) -> api.groups.removeUserFromGroup(k[1], k[0], "tenant")));
        return routes;
    }

    /** Adds the methods that the clients of the parts of a resource share. */
    private static void addNested(List<Route> routes, String client, String segment) {
        String list = SCHEMA + "/resources/{0}/" + segment;
        String item = list + "/{1}";
        routes.add(route(client + ".list", "GET", list + PAGE, nested(client, "list", 1)));
        routes.add(route(client + ".create", "POST", list, nested(client, "create", 1)));
        routes.add(route(client + ".get", "GET", item, nested(client, "get", 2)));
        routes.add(route(client + ".getByKey", "GET", item, nested(client, "getByKey", 2)));
        routes.add(route(client + ".delete", "DELETE", item, nested(client, "delete", 2)));
        if (!client.equals("resourceRelations")) {
            routes.add(route(client + ".update", "PATCH", item, nested(client, "update", 2)));
        }
    }

    /** Calls the overload with the fewest parameters, with null for a request body. */
    private static Call nested(String client, String name, int keys) {
        return (api, k) -> {
            Object target = ApiClient.class.getField(client).get(api);
            Method method =
                    Arrays.stream(target.getClass().getDeclaredMethods())
                            .filter(m -> m.getName().equals(name))
                            .min((a, b) -> a.getParameterCount() - b.getParameterCount())
                            .orElseThrow();
            Object[] arguments = Arrays.copyOf(k, method.getParameterCount(), Object[].class);
            if (method.getParameterCount() > keys) {
                arguments[keys] = null;
            }
            try {
                method.invoke(target, arguments);
            } catch (InvocationTargetException thrown) {
                throw (Exception) thrown.getCause();
            }
        };
    }

    static Stream<Route> routes() {
        return Stream.concat(factsRoutes().stream(), schemaRoutes().stream());
    }

    private WireServer server;

    @BeforeEach
    void start() throws IOException {
        server = new WireServer();
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private static ApiClient api(PermitConfig.Builder config) {
        return new Permit(config.build()).api;
    }

    /** Sends a call. The reply is one that some methods can't parse, which doesn't matter here. */
    private void send(Route route, ApiClient api, String... keys) throws Exception {
        server.requests.clear();
        try {
            route.call().send(api, keys);
        } catch (JsonParseException ignoredReply) {
            assertEquals(1, server.requests.size());
        } catch (IOException ignoredReply) {
            assertEquals("resourceRelations.list", route.name());
        }
    }

    private void assertSent(Route route, String target, String key) {
        assertEquals(route.method(), server.only().method());
        assertEquals(target, server.only().target(), () -> route + " with key " + key);
    }

    private void assertRefused(Route route, ApiClient api, String... keys) {
        server.requests.clear();
        Class<? extends Exception> expected =
                route.name().equals("users.sync") && keys[0] == null
                        ? PermitApiError.class
                        : IllegalArgumentException.class;
        assertThrows(
                expected,
                () -> route.call().send(api, keys),
                () -> route + " with keys " + Arrays.toString(keys));
        assertEquals(List.of(), server.requests);
    }

    private static String[] keys(Route route, int position, String key) {
        String[] keys = new String[route.keys()];
        Arrays.fill(keys, "other");
        keys[position] = key;
        return keys;
    }

    @ParameterizedTest
    @MethodSource("routes")
    void eachKeyIsSentAsOneSegment(Route route) throws Exception {
        PermitConfig.Builder config = server.config();
        if (route.target().startsWith("/v2/projects")) {
            config.withContext(new PermitContext.Builder().withOrganization("org").build());
        }
        ApiClient api = api(config);
        for (int position = 0; position < route.keys(); position++) {
            for (Map.Entry<String, String> entry : ENCODED.entrySet()) {
                send(route, api, keys(route, position, entry.getKey()));
                String target =
                        route.target()
                                .replace("{" + position + "}", entry.getValue())
                                .replaceAll("\\{\\d}", "other");
                assertSent(route, target, entry.getKey());
            }
            for (String key : REFUSED) {
                assertRefused(route, api, keys(route, position, key));
            }
        }
    }

    static List<Route> proxiedRoutes() {
        return factsRoutes();
    }

    @ParameterizedTest
    @MethodSource("proxiedRoutes")
    void refusesMoreKeysWhenFactsAreProxied(Route route) throws Exception {
        ApiClient api = api(server.config().withProxyFactsViaPdp(true));
        String proxied = route.target().replace(FACTS, "/facts");
        for (Map.Entry<String, String> entry : ENCODED.entrySet()) {
            String key = entry.getKey();
            if (REFUSED_WHEN_PROXIED.contains(key)) {
                assertRefused(route, api, key);
            } else {
                send(route, api, key);
                assertSent(route, proxied.replace("{0}", entry.getValue()), key);
            }
        }
        for (String key : REFUSED) {
            assertRefused(route, api, key);
        }
    }

    /** The methods whose keys are sent in the query or the body. */
    private static final Set<String> KEYS_OUTSIDE_THE_PATH =
            Set.of(
                    "users.getAssignedRoles",
                    "roleAssignments.list",
                    "relationshipTuples.list",
                    "conditionSetRules.list",
                    "elements.loginAs");

    @Test
    void everyMethodThatTakesAKeyIsCovered() {
        Set<String> methods = new TreeSet<>();
        for (Field client : ApiClient.class.getFields()) {
            for (Method method : client.getType().getDeclaredMethods()) {
                if (Modifier.isPublic(method.getModifiers())
                        && Arrays.asList(method.getParameterTypes()).contains(String.class)) {
                    methods.add(client.getName() + "." + method.getName());
                }
            }
        }
        methods.removeAll(KEYS_OUTSIDE_THE_PATH);
        Set<String> covered =
                routes().map(Route::name).collect(Collectors.toCollection(TreeSet::new));
        covered.retainAll(methods);
        assertEquals(methods, covered);
    }

    private static final List<Route> SCOPED =
            List.of(
                    route("users", "GET", "facts/%s/users", (api, k) -> api.users.list()),
                    route("tenants", "GET", "facts/%s/tenants", (api, k) -> api.tenants.list()),
                    route(
                            "resourceInstances",
                            "GET",
                            "facts/%s/resource_instances",
                            (api, k) -> api.resourceInstances.list()),
                    route(
                            "roleAssignments",
                            "GET",
                            "facts/%s/role_assignments",
                            (api, k) -> api.roleAssignments.list()),
                    route(
                            "users.getAssignedRoles",
                            "GET",
                            "facts/%s/role_assignments",
                            (api, k) -> api.users.getAssignedRoles("alice")),
                    route(
                            "relationshipTuples",
                            "GET",
                            "facts/%s/relationship_tuples",
                            (api, k) -> api.relationshipTuples.list()),
                    route(
                            "conditionSetRules",
                            "GET",
                            "facts/%s/set_rules",
                            (api, k) -> api.conditionSetRules.list()),
                    route(
                            "resources",
                            "GET",
                            "schema/%s/resources",
                            (api, k) -> api.resources.list()),
                    route("roles", "GET", "schema/%s/roles", (api, k) -> api.roles.list()),
                    route(
                            "conditionSets",
                            "GET",
                            "schema/%s/condition_sets",
                            (api, k) -> api.conditionSets.list()),
                    route("groups", "GET", "schema/%s/groups", (api, k) -> api.groups.list()),
                    route(
                            "resourceActions",
                            "GET",
                            "schema/%s/resources/r/actions",
                            (api, k) -> api.resourceActions.list("r")),
                    route(
                            "resourceActionGroups",
                            "GET",
                            "schema/%s/resources/r/action_groups",
                            (api, k) -> api.resourceActionGroups.list("r")),
                    route(
                            "resourceAttributes",
                            "GET",
                            "schema/%s/resources/r/attributes",
                            (api, k) -> api.resourceAttributes.list("r")),
                    route(
                            "resourceRoles",
                            "GET",
                            "schema/%s/resources/r/roles",
                            (api, k) -> api.resourceRoles.list("r")),
                    route(
                            "resourceRelations.list",
                            "GET",
                            "schema/%s/resources/r/relations",
                            (api, k) -> api.resourceRelations.list("r")));

    static List<Route> scoped() {
        return SCOPED;
    }

    private ApiClient scopedApi(String project, String environment) {
        return api(
                server.config()
                        .withContext(
                                new PermitContext.Builder()
                                        .withEnvironment("org", project, environment)
                                        .build()));
    }

    @ParameterizedTest
    @MethodSource("scoped")
    void theProjectAndEnvironmentAreSentAsOneSegmentEach(Route route) throws Exception {
        send(route, scopedApi("my project", "a#b?c"));
        String path = "/v2/" + String.format(route.target(), "my%20project/a%23b%3Fc");
        String target = server.only().target();
        assertEquals(path, target.substring(0, target.indexOf('?')));
        for (String key : List.of("", "..", "a/b")) {
            assertRefused(route, scopedApi(key, "env"), "unused");
            assertRefused(route, scopedApi("project", key), "unused");
        }
    }
}
