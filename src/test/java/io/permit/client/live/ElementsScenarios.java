package io.permit.client.live;

import static io.permit.client.live.LiveEnvironment.LIVE;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.AccessRequestListOptions;
import io.permit.client.ElementsAccessRequestListOptions;
import io.permit.client.ForbiddenException;
import io.permit.client.ListOptions;
import io.permit.client.OperationApprovalListOptions;
import io.permit.client.model.AccessRequestCreateDetails;
import io.permit.client.model.AccessRequestListItem;
import io.permit.client.model.AccessRequestReview;
import io.permit.client.model.AccessRequestReviewDeny;
import io.permit.client.model.AccessRequestUserCreate;
import io.permit.client.model.ElementsConfigCreate;
import io.permit.client.model.ElementsConfigRead;
import io.permit.client.model.ElementsConfigUpdate;
import io.permit.client.model.ElementsType;
import io.permit.client.model.OperationApprovalCreateDetails;
import io.permit.client.model.OperationApprovalListItem;
import io.permit.client.model.OperationApprovalReview;
import io.permit.client.model.OperationApprovalUserCreate;
import io.permit.client.model.RequestStatus;
import io.permit.client.model.Secret;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Permit Elements: its configs, and the requests that users send and review. */
class ElementsScenarios {
    private static final ListOptions ONE_ON_A_PAGE = ListOptions.builder().perPage(1).build();
    private static final AccessRequestReview WELCOME =
            AccessRequestReview.builder().reviewerComment("Welcome").build();

    @Test
    void configs() {
        LiveData.createRole("config-admin");
        var configs = LIVE.permit.elementsConfigs();
        ElementsConfigRead created =
                configs.create(
                        ElementsConfigCreate.builder(
                                        "config-users",
                                        "Users",
                                        ElementsType.USER_MANAGEMENT,
                                        Map.of("primary_color", "#3366ff"),
                                        Map.of("LEVEL_1", List.of("config-admin")))
                                .emailNotifications(true)
                                .build());
        assertEquals(ElementsType.USER_MANAGEMENT, created.elementsType());
        // The reply of the create lists no roles.
        assertEquals(List.of("config-admin"), roles("config-users", "LEVEL_1"));
        assertEquals(1, configs.list(ONE_ON_A_PAGE).items().size());
        assertTrue(
                configs.all(ONE_ON_A_PAGE).stream()
                        .anyMatch(config -> config.id().equals(created.id())));

        ElementsConfigRead updated =
                configs.update(
                        "config-users",
                        ElementsConfigUpdate.builder(Map.of("LEVEL_2", List.of("config-admin")))
                                .name("People")
                                .build());
        assertEquals("People", updated.name());
        assertTrue(updated.emailNotifications());
        assertEquals(List.of("config-admin"), roles("config-users", "LEVEL_2"));
        assertEquals(List.of(), roles("config-users", "LEVEL_1"));

        configs.delete("config-users");
        LIVE.awaitGone("config-users", () -> configs.get(created.id()));
    }

    private static List<String> roles(String config, String level) {
        var levels = LIVE.permit.elementsConfigs().get(config).rolesToLevels();
        return levels.getOrDefault(level, List.of()).stream().map(role -> role.key()).toList();
    }

    @Test
    void accessRequestsWithTheApiKey() {
        var people = new People("ar");
        // With an API key, the requester can cancel a request only with the role of a reviewer.
        String requesterId = people.createForAccessRequests("ar-reviewer-role");
        var requests = LIVE.permit.accessRequests();
        String config = people.config;
        String tenant = people.tenant;

        var filed = requests.create(config, people.requester, tenant, wants(tenant, "ar-auditor"));
        assertEquals(RequestStatus.PENDING, filed.status());
        assertEquals(requesterId, filed.requestingUserId());
        assertEquals(filed.id(), requests.get(config, people.reviewer, tenant, filed.id()).id());
        var pending = AccessRequestListOptions.builder().status(RequestStatus.PENDING).build();
        assertEquals(
                List.of(filed.id()),
                ids(requests.list(config, people.reviewer, tenant, pending).items()));
        assertThrows(
                ForbiddenException.class,
                () -> requests.approve(config, people.requester, tenant, filed.id(), WELCOME));
        var approved = requests.approve(config, people.reviewer, tenant, filed.id(), WELCOME);
        assertEquals(RequestStatus.APPROVED, approved.status());
        assertEquals("Welcome", approved.reviewerComment());
        assertTrue(LiveData.hasRole(people.requester, "ar-auditor", tenant));

        var second = requests.create(config, people.requester, tenant, wants(tenant, "ar-billing"));
        var no = AccessRequestReviewDeny.builder().reviewerComment("Ask later").build();
        assertEquals(
                RequestStatus.DENIED,
                requests.deny(config, people.reviewer, tenant, second.id(), no).status());

        var third = requests.create(config, people.requester, tenant, wants(tenant, "ar-billing"));
        // The API refuses this call to an API key for now.
        var move = AccessRequestReview.builder().role("ar-auditor").build();
        try {
            assertEquals(
                    RequestStatus.PENDING,
                    requests.updateReviewer(config, people.reviewer, tenant, third.id(), move)
                            .status());
        } catch (ForbiddenException e) {
            assertEquals(403, e.status());
        }
        assertEquals(
                RequestStatus.CANCELED,
                requests.cancel(config, people.requester, tenant, third.id()).status());
        assertFalse(LiveData.hasRole(people.requester, "ar-billing", tenant));

        var paged = AccessRequestListOptions.builder().page(ONE_ON_A_PAGE).build();
        assertEquals(
                Map.of(
                        filed.id(), RequestStatus.APPROVED,
                        second.id(), RequestStatus.DENIED,
                        third.id(), RequestStatus.CANCELED),
                requests.all(config, people.reviewer, tenant, paged).stream()
                        .collect(
                                Collectors.toMap(
                                        AccessRequestListItem::id, AccessRequestListItem::status)));
    }

    @Test
    void accessRequestsOfALogin() {
        var people = new People("sar");
        people.createForAccessRequests("sar-member-role");
        var elements = LIVE.permit.elements();
        String config = people.config;
        String tenant = people.tenant;
        Secret requester = login(people.requester, tenant);
        Secret reviewer = login(people.reviewer, tenant);

        var filed = elements.createAccessRequest(config, requester, wants(tenant, "sar-auditor"));
        assertEquals(filed.id(), elements.getAccessRequest(config, reviewer, filed.id()).id());
        var pending =
                ElementsAccessRequestListOptions.builder().status(RequestStatus.PENDING).build();
        assertEquals(
                List.of(filed.id()),
                ids(elements.listAccessRequests(config, reviewer, pending).items()));
        assertThrows(
                ForbiddenException.class,
                () -> elements.approveAccessRequest(config, requester, filed.id(), WELCOME));
        assertEquals(
                RequestStatus.APPROVED,
                elements.approveAccessRequest(config, reviewer, filed.id(), WELCOME).status());
        assertTrue(LiveData.hasRole(people.requester, "sar-auditor", tenant));

        var second = elements.createAccessRequest(config, requester, wants(tenant, "sar-billing"));
        var no = AccessRequestReviewDeny.builder().reviewerComment("Ask later").build();
        assertEquals(
                RequestStatus.DENIED,
                elements.denyAccessRequest(config, reviewer, second.id(), no).status());

        var third = elements.createAccessRequest(config, requester, wants(tenant, "sar-billing"));
        var move =
                AccessRequestReview.builder()
                        .role("sar-auditor")
                        .reviewerComment("This one fits")
                        .build();
        var moved = elements.updateAccessRequestReviewer(config, reviewer, third.id(), move);
        assertEquals(RequestStatus.PENDING, moved.status());
        assertEquals("This one fits", moved.reviewerComment());
        assertEquals(
                RequestStatus.CANCELED,
                elements.cancelAccessRequest(config, requester, third.id()).status());

        var paged =
                ElementsAccessRequestListOptions.builder()
                        .tenant(tenant)
                        .page(ONE_ON_A_PAGE)
                        .build();
        assertEquals(
                Set.of(filed.id(), second.id(), third.id()),
                elements.allAccessRequests(config, reviewer, paged).stream()
                        .map(AccessRequestListItem::id)
                        .collect(Collectors.toSet()));
    }

    @Test
    void operationApprovals() {
        var people = new People("oa");
        LiveData.createResource("oa-doc", "operate", "review", "approve", "deny");
        // Permit looks for these two keys.
        LiveData.createResourceRole("oa-doc", "_Approved_", "operate");
        LiveData.createResourceRole("oa-doc", "_Reviewer_", "review", "approve", "deny");
        LiveData.createRole("oa-member-role");
        people.create("oa-member-role", "oa-member-role");
        for (String key : List.of("readme", "other")) {
            LiveData.createInstance("oa-doc", key, people.tenant);
        }
        LiveData.assignRole(people.reviewer, "_Reviewer_", people.tenant, "oa-doc:readme");
        createConfig(
                people.config,
                ElementsType.OPERATION_APPROVAL,
                Map.of("resource", "oa-doc"),
                Map.of("LEVEL_1", List.of("oa-member-role")));
        var elements = LIVE.permit.elements();
        String config = people.config;
        Secret requester = login(people.requester, people.tenant);
        Secret reviewer = login(people.reviewer, people.tenant);
        var looking = OperationApprovalReview.builder().reviewerComment("Looking").build();

        var first = elements.createOperationApproval(config, requester, on("readme", people));
        assertEquals(RequestStatus.PENDING, first.status());
        assertEquals(first.id(), elements.getOperationApproval(config, reviewer, first.id()).id());
        assertThrows(
                ForbiddenException.class,
                () -> elements.approveOperationApproval(config, requester, first.id(), looking));
        assertEquals(
                "Looking",
                elements.updateOperationApprovalReviewer(config, reviewer, first.id(), looking)
                        .reviewerComment());
        assertEquals(
                RequestStatus.APPROVED,
                elements.approveOperationApproval(config, reviewer, first.id(), looking).status());
        assertTrue(LiveData.hasRole(people.requester, "_Approved_", people.tenant));

        var second = elements.createOperationApproval(config, requester, on("readme", people));
        assertEquals(
                RequestStatus.DENIED,
                elements.denyOperationApproval(config, reviewer, second.id(), looking).status());
        var third = elements.createOperationApproval(config, requester, on("readme", people));
        var hidden = elements.createOperationApproval(config, requester, on("other", people));
        assertThrows(
                ForbiddenException.class,
                () -> elements.getOperationApproval(config, reviewer, hidden.id()));
        var pending = OperationApprovalListOptions.builder().status(RequestStatus.PENDING).build();
        assertEquals(
                List.of(third.id()),
                elements.listOperationApprovals(config, reviewer, pending).items().stream()
                        .map(OperationApprovalListItem::id)
                        .toList());
        for (String id : List.of(third.id(), hidden.id())) {
            assertEquals(
                    RequestStatus.CANCELED,
                    elements.cancelOperationApproval(config, requester, id).status());
        }
    }

    /** The users of one scenario, whose keys start with its name. */
    private static final class People {
        final String name;
        final String tenant;
        final String requester;
        final String reviewer;
        final String config;

        People(String name) {
            this.name = name;
            this.tenant = name + "-tenant";
            this.requester = name + "-requester";
            this.reviewer = name + "-reviewer";
            this.config = name + "-config";
        }

        /** Returns the ID of the requester. */
        String create(String requesterRole, String reviewerRole) {
            LiveData.createTenant(tenant);
            String id = LiveData.createUser(requester);
            LiveData.createUser(reviewer);
            LiveData.assignRole(requester, requesterRole, tenant);
            LiveData.assignRole(reviewer, reviewerRole, tenant);
            return id;
        }

        String createForAccessRequests(String requesterRole) {
            List<String> others =
                    List.of(name + "-member-role", name + "-auditor", name + "-billing");
            LiveData.createRole(name + "-reviewer-role");
            for (String role : others) LiveData.createRole(role);
            String id = create(requesterRole, name + "-reviewer-role");
            createConfig(
                    config,
                    ElementsType.APPROVAL_FLOW,
                    Map.of(),
                    Map.of("LEVEL_1", List.of(name + "-reviewer-role"), "LEVEL_3", others));
            return id;
        }
    }

    private static void createConfig(
            String key,
            ElementsType type,
            Map<String, Object> settings,
            Map<String, List<String>> levels) {
        LIVE.permit
                .elementsConfigs()
                .create(ElementsConfigCreate.builder(key, key, type, settings, levels).build());
    }

    private static Secret login(String user, String tenant) {
        return LIVE.permit.elements().loginAs(user, tenant).elementsToken();
    }

    private static AccessRequestUserCreate wants(String tenant, String role) {
        var details = AccessRequestCreateDetails.builder(tenant, role).build();
        return AccessRequestUserCreate.builder(details).reason("A live test").build();
    }

    private static OperationApprovalUserCreate on(String instance, People people) {
        var details =
                OperationApprovalCreateDetails.builder(people.tenant, "oa-doc")
                        .resourceInstance(instance)
                        .build();
        return OperationApprovalUserCreate.builder(details).reason("A live test").build();
    }

    private static List<String> ids(List<AccessRequestListItem> requests) {
        return requests.stream().map(AccessRequestListItem::id).toList();
    }
}
