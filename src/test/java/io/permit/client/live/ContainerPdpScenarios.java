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

import io.permit.client.AuthZenDecision;
import io.permit.client.AuthZenEvaluation;
import io.permit.client.AuthZenResource;
import io.permit.client.AuthZenSubject;
import io.permit.client.ListOptions;
import io.permit.client.LocalRoleAssignment;
import io.permit.client.LocalRoleAssignmentListOptions;
import io.permit.client.Resource;
import io.permit.client.SyncPolicy;
import io.permit.client.TenantDetails;
import io.permit.client.User;
import io.permit.client.model.MappingRule;
import io.permit.client.model.MappingRuleHttpMethod;
import io.permit.client.model.ProxyConfigCreate;
import io.permit.client.model.ProxyConfigSecret;
import io.permit.client.model.RelationCreate;
import io.permit.client.model.RelationshipTupleCreate;
import io.permit.client.model.ResourceInstanceCreate;
import io.permit.client.model.ResourceInstanceUpdate;
import io.permit.client.model.RoleAssignmentCreate;
import io.permit.client.model.TenantCreate;
import io.permit.client.model.UserCreate;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** What only the PDP container serves. The run with the cloud PDP leaves this class out. */
class ContainerPdpScenarios {
    private static final Duration WAIT = Duration.ofSeconds(10);

    @Test
    void checkInAllTenants() {
        LiveData.createReports();
        LIVE.await(
                "the tenants in which the member reads",
                () ->
                        LIVE
                                .permit
                                .checkInAllTenants(User.of(MEMBER), "read", Resource.of("report"))
                                .stream()
                                .map(TenantDetails::key)
                                .collect(Collectors.toSet()),
                Set.of(TENANT_A, TENANT_B)::equals);
    }

    @Test
    void localRoleAssignments() {
        LiveData.createReports();
        Set<String> both = Set.of("report-reader", "report-writer");
        var ofMember = LocalRoleAssignmentListOptions.builder().user(MEMBER);
        LIVE.await(
                "the role assignments in the PDP",
                () -> roles(LIVE.permit.getLocalRoleAssignments(ofMember.build()).items()),
                both::equals);
        var paged = ofMember.page(ListOptions.builder().perPage(1).build()).build();
        assertEquals(both, roles(LIVE.permit.getAllLocalRoleAssignments(paged).stream().toList()));
    }

    private static Set<String> roles(List<LocalRoleAssignment> assignments) {
        return assignments.stream().map(LocalRoleAssignment::role).collect(Collectors.toSet());
    }

    @Test
    void authZen() {
        LiveData.createReports();
        var authZen = LIVE.permit.authZen();
        assertTrue(authZen.metadata().accessEvaluationEndpoint().endsWith("/access/v1/evaluation"));

        AuthZenSubject member = AuthZenSubject.of("user", MEMBER);
        AuthZenSubject owner = AuthZenSubject.of("user", OWNER);
        AuthZenSubject stranger = AuthZenSubject.of("user", STRANGER);
        AuthZenResource reports = AuthZenResource.of("report").inTenant(TENANT_A);
        AuthZenResource document = AuthZenResource.of("report", "doc-1").inTenant(TENANT_A);
        LIVE.await(
                "the three evaluations",
                () ->
                        authZen
                                .evaluations(
                                        List.of(
                                                AuthZenEvaluation.of(member, "read", reports),
                                                AuthZenEvaluation.of(stranger, "read", reports),
                                                AuthZenEvaluation.of(owner, "read", document)))
                                .stream()
                                .map(AuthZenDecision::decision)
                                .toList(),
                List.of(true, false, true)::equals);
        assertTrue(authZen.evaluation(AuthZenEvaluation.of(member, "read", reports)).decision());
        assertFalse(authZen.evaluation(AuthZenEvaluation.of(stranger, "read", reports)).decision());

        // The PDP reads the data of the searches from another copy, which can come later.
        Map<String, Object> context = Map.of("from", "test");
        Set<String> readers = Set.of(MEMBER, OWNER);
        LIVE.await(
                "the subjects",
                () -> subjects(authZen.searchSubjects("user", "read", document)),
                readers::equals);
        assertEquals(readers, subjects(authZen.searchSubjects("user", "read", document, context)));
        LIVE.await(
                "the resources",
                () -> ids(authZen.searchResources(owner, "read", "report")),
                List.of("doc-1")::equals);
        assertEquals(
                List.of("doc-1"), ids(authZen.searchResources(owner, "read", "report", context)));
        Set<String> actions = Set.of("report:read", "report:write");
        AuthZenResource anyReport = AuthZenResource.of("report");
        LIVE.await(
                "the actions",
                () -> Set.copyOf(authZen.searchActions(owner, anyReport)),
                actions::equals);
        assertEquals(actions, Set.copyOf(authZen.searchActions(owner, anyReport, context)));
    }

    private static Set<String> subjects(List<AuthZenSubject> subjects) {
        return subjects.stream().map(AuthZenSubject::id).collect(Collectors.toSet());
    }

    private static List<String> ids(List<AuthZenResource> resources) {
        return resources.stream().map(AuthZenResource::id).toList();
    }

    @Test
    void checkUrl() {
        LiveData.createReports();
        String url = "https://app.example.com/reports";
        var rule =
                MappingRule.builder(MappingRuleHttpMethod.GET, url, "report")
                        .action("read")
                        .build();
        LIVE.permit
                .proxyConfigs()
                .create(
                        ProxyConfigCreate.builder("proxy-reports", "Reports")
                                .secret(ProxyConfigSecret.bearer("a-token"))
                                .mappingRules(List.of(rule))
                                .build());
        LIVE.await(
                "the rule of the URL",
                () -> LIVE.permit.checkUrl(User.of(MEMBER), "GET", url, TENANT_A),
                allowed -> allowed);
        assertFalse(LIVE.permit.checkUrl(User.of(STRANGER), "GET", url, TENANT_A));
        assertFalse(LIVE.permit.checkUrl(User.of(MEMBER), "DELETE", url, TENANT_A));
    }

    @Test
    void factsThroughThePdp() {
        LiveData.createResource("via-doc", "read");
        LiveData.createResource("via-folder", "read");
        LIVE.permit
                .resourceRelations()
                .create("via-doc", RelationCreate.builder("parent", "P", "via-folder").build());
        LiveData.createTenant("via-tenant");
        var instances = LIVE.permitViaPdp.resourceInstances();
        var created =
                instances
                        .waitForSync(WAIT)
                        .create(
                                ResourceInstanceCreate.builder("budget", "via-doc", "via-tenant")
                                        .build());
        assertEquals(created.id(), instances.get("via-doc:budget").id());
        var update = ResourceInstanceUpdate.builder().attributes(Map.of("size", 3)).build();
        var updated =
                instances.waitForSync(WAIT, SyncPolicy.IGNORE).update("via-doc:budget", update);
        assertEquals(3, ((Number) updated.attributes().get("size")).intValue());

        LiveData.createInstance("via-folder", "finance", "via-tenant");
        var tuple =
                LIVE.permitViaPdp
                        .relationshipTuples()
                        .waitForSync(WAIT)
                        .create(
                                RelationshipTupleCreate.builder(
                                                "via-folder:finance", "parent", "via-doc:budget")
                                        .build());
        assertEquals("via-doc:budget", tuple.objectKey());

        instances.delete("via-doc:budget");
        LIVE.awaitGone("budget", () -> LIVE.permit.resourceInstances().get("via-doc:budget"));
    }

    @Test
    void usersThroughThePdp() {
        LiveData.createResource("sync-doc", "read");
        LiveData.createRole("sync-reader", "sync-doc:read");
        var tenants = LIVE.permitViaPdp.tenants();
        for (String key : List.of("sync-a", "sync-b")) {
            var tenant = TenantCreate.builder(key, key).build();
            var waiting =
                    key.equals("sync-a")
                            ? tenants.waitForSync(WAIT)
                            : tenants.waitForSync(WAIT, SyncPolicy.IGNORE);
            assertEquals(key, waiting.create(tenant).key());
        }
        var users = LIVE.permitViaPdp.users();
        assertTrue(users.waitForSync(WAIT).sync(UserCreate.builder("sync-ann").build()).created());
        users.waitForSync(WAIT, SyncPolicy.IGNORE).create(UserCreate.builder("sync-bob").build());

        var assignments = LIVE.permitViaPdp.roleAssignments();
        assignments
                .waitForSync(WAIT)
                .assign(
                        RoleAssignmentCreate.builder("sync-reader", "sync-ann")
                                .tenant("sync-a")
                                .build());
        assignments
                .waitForSync(WAIT, SyncPolicy.IGNORE)
                .assign(
                        RoleAssignmentCreate.builder("sync-reader", "sync-bob")
                                .tenant("sync-b")
                                .build());
        // The role itself can take longer than the assignment.
        LIVE.await("ann reads in A", () -> reads("sync-ann", "sync-a"), allowed -> allowed);
        LIVE.await("bob reads in B", () -> reads("sync-bob", "sync-b"), allowed -> allowed);
        assertFalse(reads("sync-ann", "sync-b"));
    }

    private static boolean reads(String user, String tenant) {
        return LIVE.permit.check(User.of(user), "read", Resource.of("sync-doc").inTenant(tenant));
    }
}
