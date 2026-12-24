package io.permit.client.live;

import static io.permit.client.live.LiveEnvironment.LIVE;

import io.permit.client.model.ActionBlockEditable;
import io.permit.client.model.ResourceCreate;
import io.permit.client.model.ResourceInstanceCreate;
import io.permit.client.model.ResourceRoleCreate;
import io.permit.client.model.RoleAssignmentCreate;
import io.permit.client.model.RoleCreate;
import io.permit.client.model.TenantCreate;
import io.permit.client.model.UserCreate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Creates what a scenario needs before it starts. */
final class LiveData {
    static final String TENANT_A = "reports-a";
    static final String TENANT_B = "reports-b";
    static final String TENANT_C = "reports-c";

    /** Reads in tenant A, and reads and writes in tenant B. */
    static final String MEMBER = "report-member";

    /** Reads and writes report:doc-1 of tenant A alone. */
    static final String OWNER = "report-owner-of-doc-1";

    /** Has no role. */
    static final String STRANGER = "report-stranger";

    private static boolean reportsCreated;

    private LiveData() {}

    static Map<String, ActionBlockEditable> actions(String... keys) {
        Map<String, ActionBlockEditable> actions = new LinkedHashMap<>();
        for (String key : keys) actions.put(key, ActionBlockEditable.builder().build());
        return actions;
    }

    static void createResource(String key, String... actions) {
        LIVE.permit.resources().create(ResourceCreate.builder(key, key, actions(actions)).build());
    }

    static void createRole(String key, String... permissions) {
        LIVE.permit
                .roles()
                .create(RoleCreate.builder(key, key).permissions(List.of(permissions)).build());
    }

    static void createResourceRole(String resource, String key, String... actions) {
        LIVE.permit
                .resourceRoles()
                .create(
                        resource,
                        ResourceRoleCreate.builder(key, key).permissions(List.of(actions)).build());
    }

    static void createInstance(String resource, String key, String tenant) {
        LIVE.permit
                .resourceInstances()
                .create(ResourceInstanceCreate.builder(key, resource, tenant).build());
    }

    static void createTenant(String key) {
        LIVE.permit.tenants().create(TenantCreate.builder(key, key).build());
    }

    /** Returns the ID of the user. */
    static String createUser(String key) {
        return LIVE.permit.users().create(UserCreate.builder(key).build()).id();
    }

    static void assignRole(String user, String role, String tenant) {
        LIVE.permit
                .roleAssignments()
                .assign(RoleAssignmentCreate.builder(role, user).tenant(tenant).build());
    }

    static void assignRole(String user, String role, String tenant, String instance) {
        LIVE.permit
                .roleAssignments()
                .assign(
                        RoleAssignmentCreate.builder(role, user)
                                .tenant(tenant)
                                .resourceInstance(instance)
                                .build());
    }

    static boolean hasRole(String user, String role, String tenant) {
        return LIVE.permit.users().getAssignedRoles(user, tenant).stream()
                .anyMatch(assignment -> assignment.role().equals(role));
    }

    /**
     * Creates the reports that the scenarios about decisions share, so that a run waits only once
     * for the PDP. Tenant C has no user.
     */
    static synchronized void createReports() {
        if (reportsCreated) return;
        reportsCreated = true;
        createResource("report", "read", "write", "delete");
        createRole("report-reader", "report:read");
        createRole("report-writer", "report:read", "report:write");
        createResourceRole("report", "report-owner", "read", "write");
        for (String tenant : List.of(TENANT_A, TENANT_B, TENANT_C)) createTenant(tenant);
        for (String user : List.of(MEMBER, OWNER, STRANGER)) createUser(user);
        createInstance("report", "doc-1", TENANT_A);
        createInstance("report", "doc-2", TENANT_A);
        assignRole(MEMBER, "report-reader", TENANT_A);
        assignRole(MEMBER, "report-writer", TENANT_B);
        assignRole(OWNER, "report-owner", TENANT_A, "report:doc-1");
    }
}
