package io.permit.client.live;

import static io.permit.client.live.LiveData.MEMBER;
import static io.permit.client.live.LiveData.OWNER;
import static io.permit.client.live.LiveData.STRANGER;
import static io.permit.client.live.LiveData.TENANT_A;
import static io.permit.client.live.LiveData.TENANT_B;
import static io.permit.client.live.LiveEnvironment.LIVE;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.AuditLogListOptions;
import io.permit.client.CheckRequest;
import io.permit.client.ObjectPermissions;
import io.permit.client.Resource;
import io.permit.client.TenantDetails;
import io.permit.client.User;
import io.permit.client.UserPermissionsQuery;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Decisions that the PDP container and the cloud PDP both make. */
class DecisionScenarios {
    private static final User MEMBER_USER = User.of(MEMBER);
    private static final User OWNER_USER = User.of(OWNER);

    /** Waits for what only the data of the scenarios allows, so that a denial then means one. */
    @BeforeAll
    static void waitForTheData() {
        LiveData.createReports();
        for (CheckRequest check :
                List.of(
                        CheckRequest.of(MEMBER_USER, "read", in(TENANT_A)),
                        CheckRequest.of(MEMBER_USER, "write", in(TENANT_B)),
                        CheckRequest.of(OWNER_USER, "write", report("doc-1")))) {
            LIVE.await(
                    check.toString(),
                    () -> LIVE.permit.check(check.user(), check.action(), check.resource()),
                    allowed -> allowed);
        }
    }

    @Test
    void check() {
        assertFalse(LIVE.permit.check(MEMBER_USER, "write", in(TENANT_A)));
        assertFalse(LIVE.permit.check(MEMBER_USER, "delete", in(TENANT_B)));
        assertFalse(LIVE.permit.check(OWNER_USER, "write", report("doc-2")));
        assertFalse(LIVE.permit.check(User.of(STRANGER), "read", in(TENANT_A)));
        assertTrue(LIVE.permit.check(MEMBER_USER, "read", in(TENANT_A), Map.of("from", "test")));
    }

    @Test
    void bulkCheck() {
        assertEquals(
                List.of(true, false, true),
                LIVE.permit.bulkCheck(
                        List.of(
                                CheckRequest.of(MEMBER_USER, "read", in(TENANT_A)),
                                CheckRequest.of(User.of(STRANGER), "read", in(TENANT_A)),
                                CheckRequest.of(OWNER_USER, "write", report("doc-1")))));
    }

    @Test
    void filterObjects() {
        assertEquals(
                List.of("doc-1"),
                LIVE.permit.filterObjects(
                        OWNER_USER, "read", List.of("doc-2", "doc-1"), DecisionScenarios::report));
    }

    @Test
    void getUserTenants() {
        LIVE.await(
                "the tenants of the member",
                () ->
                        LIVE.permit.getUserTenants(MEMBER_USER).stream()
                                .map(TenantDetails::key)
                                .collect(Collectors.toSet()),
                Set.of(TENANT_A, TENANT_B)::equals);
    }

    @Test
    void getUserPermissions() {
        String tenant = "__tenant:" + TENANT_A;
        var query = UserPermissionsQuery.of(MEMBER_USER).withTenants(List.of(TENANT_A));
        Map<String, ObjectPermissions> member =
                LIVE.await(
                        "the permissions of the member",
                        () -> LIVE.permit.getUserPermissions(query),
                        found ->
                                found.containsKey(tenant)
                                        && found.get(tenant).permissions().contains("report:read"));
        assertEquals(Set.of(tenant), member.keySet());
        assertEquals(TENANT_A, member.get(tenant).tenant().key());

        var ofReports = UserPermissionsQuery.of(OWNER_USER).withResourceTypes(List.of("report"));
        Map<String, ObjectPermissions> owner =
                LIVE.await(
                        "the permissions of the owner",
                        () -> LIVE.permit.getUserPermissions(ofReports),
                        found ->
                                found.containsKey("report:doc-1")
                                        && found.get("report:doc-1")
                                                .permissions()
                                                .contains("report:write"));
        assertEquals(Set.of("report:doc-1"), owner.keySet());
        assertEquals("doc-1", owner.get("report:doc-1").resource().key());
    }

    @Test
    void getAuthorizedUsers() {
        var found =
                LIVE.await(
                        "the users who may read doc-1",
                        () -> LIVE.permit.getAuthorizedUsers("read", report("doc-1")),
                        users -> users.users().keySet().equals(Set.of(MEMBER, OWNER)));
        assertEquals("report:doc-1", found.resource());
        assertEquals(TENANT_A, found.tenant());
        var owner = found.users().get(OWNER).get(0);
        assertEquals("report:doc-1", owner.resource());
        assertEquals("report#report-owner", owner.role());
        var context = Map.of("from", "test");
        assertEquals(
                found.users().keySet(),
                LIVE.permit.getAuthorizedUsers("read", report("doc-1"), context).users().keySet());
    }

    @Test
    void auditLogs() {
        User user = User.of("audited-user");
        assertFalse(LIVE.permit.check(user, "read", in(TENANT_A)));
        var logs = LIVE.permit.auditLogs();
        var filter = AuditLogListOptions.builder().users(List.of(user.key())).build();
        String id =
                LIVE.await(
                                "the audit log",
                                () -> logs.all(filter).stream().toList(),
                                found -> !found.isEmpty())
                        .get(0)
                        .id();
        LIVE.await(
                "the list of the audit log",
                () -> logs.list(filter).items(),
                found -> found.stream().anyMatch(log -> log.id().equals(id)));
        // The get of a log can lag behind the list.
        var log = LIVE.await("the get of the audit log", () -> logs.get(id), found -> true);
        assertEquals(user.key(), log.userKey());
        assertEquals("read", log.action());
        assertEquals(false, log.decision());
    }

    private static Resource in(String tenant) {
        return Resource.of("report").inTenant(tenant);
    }

    private static Resource report(String key) {
        return Resource.of("report", key).inTenant(TENANT_A);
    }
}
