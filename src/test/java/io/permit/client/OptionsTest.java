package io.permit.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.model.ApiKeyObjectType;
import io.permit.client.model.AuditLogQueryType;
import io.permit.client.model.ConditionSetType;
import io.permit.client.model.RequestStatus;
import io.permit.client.model.SearchOperator;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Each option is read back as it was set, and shows in the text of the options. */
class OptionsTest {
    private static final ListOptions PAGE = ListOptions.builder().page(3).perPage(7).build();
    private static final List<String> KEYS = List.of("k1", "k2");

    private static void names(Object options, Object... values) {
        String text = options.toString();
        assertTrue(text.startsWith(options.getClass().getSimpleName()), text);
        for (Object value : values) assertTrue(text.contains(value.toString()), text);
    }

    private static void hides(Object options, String personal) {
        assertFalse(options.toString().contains(personal), options.toString());
    }

    @Test
    void retryPolicy() {
        assertEquals(
                "RetryPolicy[maxRetries=2, maxBackoff=PT1S]",
                RetryPolicy.of(2, Duration.ofSeconds(1)).toString());
    }

    @Test
    void localRoleAssignments() {
        LocalRoleAssignmentListOptions options =
                LocalRoleAssignmentListOptions.builder()
                        .page(PAGE)
                        .user("ann")
                        .role("admin")
                        .tenant("acme")
                        .resource("doc")
                        .resourceInstance("budget")
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("ann", options.user());
        assertEquals("admin", options.role());
        assertEquals("acme", options.tenant());
        assertEquals("doc", options.resource());
        assertEquals("budget", options.resourceInstance());
        names(options, PAGE, "ann", "admin", "acme", "doc", "budget");
    }

    @Test
    void accessRequests() {
        RequestStatus status = RequestStatus.APPROVED;
        AccessRequestListOptions options =
                AccessRequestListOptions.builder()
                        .page(PAGE)
                        .status(status)
                        .role("admin")
                        .resource("doc")
                        .resourceInstance("budget")
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals(status, options.status());
        assertEquals("admin", options.role());
        assertEquals("doc", options.resource());
        assertEquals("budget", options.resourceInstance());
        names(options, PAGE, status, "admin", "doc", "budget");
    }

    @Test
    void elementsAccessRequests() {
        RequestStatus status = RequestStatus.APPROVED;
        ElementsAccessRequestListOptions options =
                ElementsAccessRequestListOptions.builder()
                        .page(PAGE)
                        .status(status)
                        .tenant("acme")
                        .role("admin")
                        .resource("doc")
                        .resourceInstance("budget")
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals(status, options.status());
        assertEquals("acme", options.tenant());
        assertEquals("admin", options.role());
        assertEquals("doc", options.resource());
        assertEquals("budget", options.resourceInstance());
        names(options, PAGE, status, "acme", "admin", "doc", "budget");
    }

    @Test
    void operationApprovals() {
        RequestStatus status = RequestStatus.APPROVED;
        OperationApprovalListOptions options =
                OperationApprovalListOptions.builder()
                        .page(PAGE)
                        .status(status)
                        .resource("doc")
                        .resourceInstance("budget")
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals(status, options.status());
        assertEquals("doc", options.resource());
        assertEquals("budget", options.resourceInstance());
        names(options, PAGE, status, "doc", "budget");
    }

    @Test
    void apiKeys() {
        ApiKeyObjectType type = ApiKeyObjectType.PROJECT;
        ApiKeyListOptions options =
                ApiKeyListOptions.builder().page(PAGE).objectType(type).projectId("p1").build();
        assertEquals(PAGE, options.page());
        assertEquals(type, options.objectType());
        assertEquals("p1", options.projectId());
        names(options, PAGE, type, "p1");
    }

    @Test
    void auditLogs() {
        AuditLogQueryType type = AuditLogQueryType.CHECK;
        Instant from = Instant.parse("2026-01-02T03:04:05Z");
        Instant to = from.plus(Duration.ofDays(1));
        AuditLogListOptions options =
                AuditLogListOptions.builder()
                        .page(PAGE)
                        .pdpId("pdp1")
                        .users(KEYS)
                        .decision(true)
                        .resources(List.of("doc"))
                        .tenant("acme")
                        .action("read")
                        .between(from, to)
                        .queryType(type)
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("pdp1", options.pdpId());
        assertEquals(KEYS, options.users());
        assertEquals(true, options.decision());
        assertEquals(List.of("doc"), options.resources());
        assertEquals("acme", options.tenant());
        assertEquals("read", options.action());
        assertEquals(from, options.from());
        assertEquals(to, options.to());
        assertEquals(type, options.queryType());
        names(options, PAGE, "pdp1", true, "[doc]", "acme", "read", from, to, type);
        hides(options, "k1");
        assertEquals(false, AuditLogListOptions.builder().decision(false).build().decision());
    }

    @Test
    void conditionSets() {
        ConditionSetType type = ConditionSetType.RESOURCESET;
        ConditionSetListOptions options =
                ConditionSetListOptions.builder()
                        .page(PAGE)
                        .search("gold")
                        .type(type)
                        .includeTotalCount(true)
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("gold", options.search());
        assertEquals(type, options.type());
        assertEquals(true, options.includeTotalCount());
        assertEquals(false, ConditionSetListOptions.builder().build().includeTotalCount());
        names(options, PAGE, "gold", type, true);
    }

    @Test
    void conditionSetRules() {
        ConditionSetRuleListOptions options =
                ConditionSetRuleListOptions.builder()
                        .page(PAGE)
                        .userSet("us")
                        .permission("doc:read")
                        .resourceSet("rs")
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("us", options.userSet());
        assertEquals("doc:read", options.permission());
        assertEquals("rs", options.resourceSet());
        names(options, PAGE, "us", "doc:read", "rs");
    }

    @Test
    void groups() {
        GroupListOptions options =
                GroupListOptions.builder()
                        .page(PAGE)
                        .tenant("acme")
                        .resource("doc")
                        .search("eng")
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("acme", options.tenant());
        assertEquals("doc", options.resource());
        assertEquals("eng", options.search());
        names(options, PAGE, "acme", "doc");
        hides(options, "eng");
    }

    @Test
    void relationshipTuples() {
        RelationshipTupleListOptions options =
                RelationshipTupleListOptions.builder()
                        .page(PAGE)
                        .tenant("acme")
                        .subject("folder:a")
                        .relation("parent")
                        .objectKey("doc:b")
                        .subjectType("folder")
                        .objectType("doc")
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("acme", options.tenant());
        assertEquals("folder:a", options.subject());
        assertEquals("parent", options.relation());
        assertEquals("doc:b", options.objectKey());
        assertEquals("folder", options.subjectType());
        assertEquals("doc", options.objectType());
        names(options, PAGE, "acme", "folder:a", "parent", "doc:b", "folder", "doc");
    }

    @Test
    void resourceInstances() {
        ResourceInstanceListOptions options =
                ResourceInstanceListOptions.builder()
                        .page(PAGE)
                        .tenant("acme")
                        .resource("doc")
                        .search(KEYS)
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("acme", options.tenant());
        assertEquals("doc", options.resource());
        assertEquals(KEYS, options.search());
        names(options, PAGE, "acme", "doc", KEYS);
    }

    @Test
    void resources() {
        ResourceListOptions options =
                ResourceListOptions.builder()
                        .page(PAGE)
                        .search("doc")
                        .attributeEquals("k", "secret")
                        .includeBuiltIn(true)
                        .includeTotalCount(true)
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("doc", options.search());
        assertEquals(true, options.includeBuiltIn());
        assertEquals(true, options.includeTotalCount());
        ResourceListOptions defaults = ResourceListOptions.builder().build();
        assertEquals(false, defaults.includeBuiltIn());
        assertEquals(false, defaults.includeTotalCount());
        assertEquals(Map.of("k", "secret"), options.attributes());
        names(options, PAGE, "doc", true);
        hides(options, "secret");
    }

    @Test
    void resourceActions() {
        ResourceActionListOptions options =
                ResourceActionListOptions.builder()
                        .page(PAGE)
                        .attributeEquals("k", "secret")
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals(Map.of("k", "secret"), options.attributes());
        names(options, PAGE);
        hides(options, "secret");
    }

    @Test
    void resourceActionGroups() {
        ResourceActionGroupListOptions options =
                ResourceActionGroupListOptions.builder()
                        .page(PAGE)
                        .attributeEquals("k", "secret")
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals(Map.of("k", "secret"), options.attributes());
        names(options, PAGE);
        hides(options, "secret");
    }

    @Test
    void roleAssignments() {
        RoleAssignmentListOptions options =
                RoleAssignmentListOptions.builder()
                        .page(PAGE)
                        .users(KEYS)
                        .roles(List.of("admin"))
                        .tenants(List.of("acme"))
                        .resource("doc")
                        .resourceInstance("budget")
                        .includeTotalCount(true)
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals(KEYS, options.users());
        assertEquals(List.of("admin"), options.roles());
        assertEquals(List.of("acme"), options.tenants());
        assertEquals("doc", options.resource());
        assertEquals("budget", options.resourceInstance());
        names(options, PAGE, KEYS, "[admin]", "[acme]", "doc", "budget");
    }

    @Test
    void roles() {
        RoleListOptions options =
                RoleListOptions.builder()
                        .page(PAGE)
                        .search("adm")
                        .attributeEquals("k", "secret")
                        .includeTotalCount(true)
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("adm", options.search());
        assertEquals(true, options.includeTotalCount());
        assertEquals(false, RoleListOptions.builder().build().includeTotalCount());
        assertEquals(Map.of("k", "secret"), options.attributes());
        names(options, PAGE, "adm", true);
        hides(options, "secret");
    }

    @Test
    void tenants() {
        TenantListOptions options =
                TenantListOptions.builder()
                        .page(PAGE)
                        .search("acme")
                        .attributeEquals("k", "secret")
                        .includeTotalCount(true)
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("acme", options.search());
        assertEquals(Map.of("k", "secret"), options.attributes());
        assertEquals(true, options.includeTotalCount());
        assertEquals(false, TenantListOptions.builder().build().includeTotalCount());
        names(options, PAGE, "acme", true);
        hides(options, "secret");
    }

    @Test
    void tenantUsers() {
        TenantUserListOptions options =
                TenantUserListOptions.builder()
                        .page(PAGE)
                        .search("ann")
                        .role("admin")
                        .includeResourceInstanceRoles(true)
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("ann", options.search());
        assertEquals("admin", options.role());
        assertEquals(true, options.includeResourceInstanceRoles());
        assertEquals(false, TenantUserListOptions.builder().build().includeResourceInstanceRoles());
        names(options, PAGE, "admin", true);
        hides(options, "ann");
    }

    @Test
    void userInvites() {
        UserInviteListOptions options =
                UserInviteListOptions.builder()
                        .page(PAGE)
                        .role("admin")
                        .tenant("acme")
                        .search("ann")
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("admin", options.role());
        assertEquals("acme", options.tenant());
        assertEquals("ann", options.search());
        names(options, PAGE, "admin", "acme");
        hides(options, "ann");
    }

    @Test
    void users() {
        SearchOperator operator = SearchOperator.ENDSWITH;
        UserListOptions options =
                UserListOptions.builder()
                        .page(PAGE)
                        .search("ann")
                        .searchOperator(operator)
                        .role("admin")
                        .includeResourceInstanceRoles(true)
                        .build();
        assertEquals(PAGE, options.page());
        assertEquals("ann", options.search());
        assertEquals(operator, options.searchOperator());
        assertEquals("admin", options.role());
        assertEquals(true, options.includeResourceInstanceRoles());
        assertEquals(false, UserListOptions.builder().build().includeResourceInstanceRoles());
        names(options, PAGE, operator, "admin", true);
        hides(options, "ann");
    }
}
