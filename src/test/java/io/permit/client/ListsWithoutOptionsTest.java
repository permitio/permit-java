package io.permit.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.permit.client.model.Secret;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

/** Each list can be read without options, and then asks for a page and sets no filter. */
class ListsWithoutOptionsTest extends RoleServiceTestBase {
    private static final Secret TOKEN = Secret.of("token-token-token");
    private static final String CONFIG = "/v2/elements/p/e/config";
    private static final String FACTS = "/v2/facts/p/e/";
    private static final String GROUPS = "/v2/schema/p/e/groups/";
    private static final String RESOURCES = "/v2/schema/p/e/resources";

    private record Lists(
            String path,
            int perPage,
            Function<Permit, Page<?>> list,
            Function<Permit, Paged<?>> all) {
        @Override
        public String toString() {
            return path;
        }
    }

    private static Lists lists(
            String path, Function<Permit, Page<?>> list, Function<Permit, Paged<?>> all) {
        return new Lists(path, 100, list, all);
    }

    static Stream<Lists> lists() {
        return Stream.of(
                lists("/v2/api-key", p -> p.apiKeys().list(), p -> p.apiKeys().all()),
                lists("/v2/projects", p -> p.projects().list(), p -> p.projects().all()),
                lists(
                        "/v2/projects/k/envs",
                        p -> p.environments().list("k"),
                        p -> p.environments().all("k")),
                lists(
                        "/v2/policy_guards/scopes",
                        p -> p.policyGuards().listScopes(),
                        p -> p.policyGuards().allScopes()),
                lists(
                        "/v2/policy_guards/scopes/k/rules",
                        p -> p.policyGuards().listRules("k"),
                        p -> p.policyGuards().allRules("k")),
                lists(
                        "/v2/pdps/p/e/audit_logs",
                        p -> p.auditLogs().list(),
                        p -> p.auditLogs().all()),
                lists("/v2/pdps/p/e/configs", p -> p.pdps().list(), p -> p.pdps().all()),
                lists(CONFIG, p -> p.elementsConfigs().list(), p -> p.elementsConfigs().all()),
                lists(
                        CONFIG + "/k/access_requests",
                        p -> p.elements().listAccessRequests("k", TOKEN),
                        p -> p.elements().allAccessRequests("k", TOKEN)),
                lists(
                        FACTS + "access_requests/k/user/u/tenant/t",
                        p -> p.accessRequests().list("k", "u", "t"),
                        p -> p.accessRequests().all("k", "u", "t")),
                lists(
                        FACTS + "proxy_configs",
                        p -> p.proxyConfigs().list(),
                        p -> p.proxyConfigs().all()),
                lists(
                        FACTS + "relationship_tuples",
                        p -> p.relationshipTuples().list(),
                        p -> p.relationshipTuples().all()),
                lists(
                        FACTS + "relationship_tuples/detailed",
                        p -> p.relationshipTuples().listDetailed(),
                        p -> p.relationshipTuples().allDetailed()),
                lists(
                        FACTS + "resource_instances",
                        p -> p.resourceInstances().list(),
                        p -> p.resourceInstances().all()),
                lists(
                        FACTS + "resource_instances/detailed",
                        p -> p.resourceInstances().listDetailed(),
                        p -> p.resourceInstances().allDetailed()),
                new Lists(
                        FACTS + "role_assignments",
                        1000,
                        p -> p.roleAssignments().list(),
                        p -> p.roleAssignments().all()),
                new Lists(
                        FACTS + "role_assignments/detailed",
                        1000,
                        p -> p.roleAssignments().listDetailed(),
                        p -> p.roleAssignments().allDetailed()),
                lists(
                        FACTS + "set_rules",
                        p -> p.conditionSetRules().list(),
                        p -> p.conditionSetRules().all()),
                lists(FACTS + "tenants", p -> p.tenants().list(), p -> p.tenants().all()),
                lists(
                        FACTS + "tenants/k/users",
                        p -> p.tenants().listTenantUsers("k"),
                        p -> p.tenants().allTenantUsers("k")),
                lists(
                        FACTS + "user_invites",
                        p -> p.userInvites().list(),
                        p -> p.userInvites().all()),
                lists(FACTS + "users", p -> p.users().list(), p -> p.users().all()),
                lists(
                        "/v2/schema/p/e/condition_sets",
                        p -> p.conditionSets().list(),
                        p -> p.conditionSets().all()),
                lists(GROUPS + "direct", p -> p.groups().list(), p -> p.groups().all()),
                lists(
                        GROUPS + "k/children",
                        p -> p.groups().listChildren("k"),
                        p -> p.groups().allChildren("k")),
                lists(
                        GROUPS + "k/parents",
                        p -> p.groups().listParents("k"),
                        p -> p.groups().allParents("k")),
                lists(
                        GROUPS + "k/roles",
                        p -> p.groups().listRoles("k"),
                        p -> p.groups().allRoles("k")),
                lists(
                        GROUPS + "k/users",
                        p -> p.groups().listUsers("k"),
                        p -> p.groups().allUsers("k")),
                lists(RESOURCES, p -> p.resources().list(), p -> p.resources().all()),
                lists(
                        RESOURCES + "/k/action_groups",
                        p -> p.resourceActionGroups().list("k"),
                        p -> p.resourceActionGroups().all("k")),
                lists(
                        RESOURCES + "/k/actions",
                        p -> p.resourceActions().list("k"),
                        p -> p.resourceActions().all("k")),
                lists(
                        RESOURCES + "/k/attributes",
                        p -> p.resourceAttributes().list("k"),
                        p -> p.resourceAttributes().all("k")),
                lists(
                        RESOURCES + "/k/relations",
                        p -> p.resourceRelations().list("k"),
                        p -> p.resourceRelations().all("k")),
                lists(
                        RESOURCES + "/k/roles",
                        p -> p.resourceRoles().list("k"),
                        p -> p.resourceRoles().all("k")),
                lists("/v2/schema/p/e/roles", p -> p.roles().list(), p -> p.roles().all()),
                lists(
                        "/v2/schema/p/e/users/attributes",
                        p -> p.userAttributes().list(),
                        p -> p.userAttributes().all()));
    }

    @ParameterizedTest
    @MethodSource("lists")
    void setsNoFilter(Lists lists) {
        assertEquals(List.of(), lists.list().apply(permit).items());
        assertEquals(0, lists.all().apply(permit).stream().count());
        assertEquals(2, server.requests().size());
        assertRequest(0, "GET " + lists.path() + "?page=1", "");
        assertRequest(1, "GET " + lists.path() + "?page=1&per_page=" + lists.perPage(), "");
    }

    @Test
    void setsNoFilterForOperationApprovals() {
        assertEquals(List.of(), permit.elements().listOperationApprovals("k", TOKEN).items());
        assertSent("GET " + CONFIG + "/k/operation_approval?page=1", "");
    }

    @Test
    void everyListWithOptionsHasAFormWithoutThem() {
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (Class<?> type : typesWithLists()) {
            for (Method list : type.getMethods()) {
                int keys = list.getParameterCount() - 1;
                Class<?>[] types = list.getParameterTypes();
                if (keys < 0 || !types[keys].getSimpleName().endsWith("ListOptions")) continue;
                checked++;
                try {
                    type.getMethod(list.getName(), Arrays.copyOf(types, keys));
                } catch (NoSuchMethodException e) {
                    missing.add(list.toString());
                }
            }
        }
        assertEquals(List.of(), missing);
        // LocalRoleAssignmentsTest reads the two lists of the PDP.
        assertEquals(2 * lists().count() + 1 + 2, checked, "the lists of the client and the tests");
    }

    private static List<Class<?>> typesWithLists() {
        List<Class<?>> types = new ArrayList<>(List.of(Permit.class));
        for (Method accessor : Permit.class.getMethods()) {
            Class<?> type = accessor.getReturnType();
            if (type.getSimpleName().endsWith("Service")) types.add(type);
        }
        return types;
    }
}
