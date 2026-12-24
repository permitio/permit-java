package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.permit.client.internal.StubServer;
import io.permit.client.model.GroupAddRole;
import io.permit.client.model.GroupAssignUser;
import io.permit.client.model.GroupAssignment;
import io.permit.client.model.GroupCreate;
import io.permit.client.model.GroupRead;
import io.permit.client.model.GroupRoleRead;
import io.permit.client.model.GroupUserRead;
import io.permit.client.model.GroupWithMembers;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.List;

@Timeout(60)
class GroupsServiceTest {
    private static final String BASE = "/v2/schema/p/e/groups";
    private static final String GROUP =
            """
            {"group_instance_key": "support", "group_resource_type_key": "team",
             "group_tenant": "acme", "assigned_roles": ["document:budget#editor"],
             "users": ["u1"]}
            """;
    private static final String DIRECT_GROUP =
            """
            {"group_instance_key": "support", "group_resource_type_key": "team",
             "group_tenant": "acme", "id": "g1"}
            """;
    private static final ListOptions SECOND_PAGE = ListOptions.builder().page(2).perPage(5).build();
    private static final GroupAssignUser IN_ACME = GroupAssignUser.builder("acme").build();
    private static final GroupAssignment TIER_2 = GroupAssignment.builder("tier 2").build();
    private static final GroupAddRole EDITOR =
            GroupAddRole.builder("editor", "budget", "document", "acme").build();
    private static final String EDITOR_JSON =
            "{\"resource\":\"document\",\"resource_instance\":\"budget\",\"role\":\"editor\","
                    + "\"tenant\":\"acme\"}";

    private StubServer server;
    private Permit permit;
    private GroupsService groups;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(204, ""));
        permit =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .apiUrl(server.url())
                        .scope("p", "e")
                        .build();
        groups = permit.groups();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    @Test
    void createsAGroup() {
        server.then(reply(200, GROUP));
        GroupWithMembers group =
                groups.create(
                        GroupCreate.builder("support", "acme")
                                .groupResourceTypeKey("team")
                                .build());
        assertEquals("support", group.groupInstanceKey());
        assertEquals("acme", group.groupTenant());
        assertSent(
                "POST " + BASE,
                "{\"group_instance_key\":\"support\",\"group_resource_type_key\":\"team\","
                        + "\"group_tenant\":\"acme\"}");
    }

    @Test
    void listsGroupsWithoutFilters() {
        server.then(reply(200, page(DIRECT_GROUP)));
        Page<GroupRead> page = groups.list(GroupListOptions.builder().build());
        assertEquals("g1", page.items().get(0).id());
        assertEquals(1, page.totalCount());
        assertSent("GET " + BASE + "/direct?page=1", "");
    }

    @Test
    void listsGroupsThatMatchTheFilters() {
        server.then(reply(200, page(DIRECT_GROUP)));
        groups.list(
                GroupListOptions.builder()
                        .tenant("acme & co")
                        .resource("team")
                        .search("sup")
                        .page(SECOND_PAGE)
                        .build());
        assertSent(
                "GET "
                        + BASE
                        + "/direct?tenant=acme%20%26%20co&resource=team&search=sup"
                        + "&page=2&per_page=5",
                "");
    }

    @Test
    void refusesABlankFilter() {
        GroupListOptions.Builder options = GroupListOptions.builder();
        assertThrows(IllegalArgumentException.class, () -> options.tenant(""));
        assertThrows(IllegalArgumentException.class, () -> options.resource(" "));
    }

    @Test
    void readsAllGroupsWithTheFilters() {
        server.then(reply(200, page(DIRECT_GROUP)), reply(200, page("")));
        GroupListOptions options = GroupListOptions.builder().tenant("acme").build();
        assertEquals("support", groups.all(options).stream().toList().get(0).groupInstanceKey());
        assertEquals(
                List.of(
                        "GET " + BASE + "/direct?tenant=acme&page=1&per_page=100 HTTP/1.1",
                        "GET " + BASE + "/direct?tenant=acme&page=2&per_page=100 HTTP/1.1"),
                server.requests().stream().map(StubServer.Request::line).toList());
    }

    @Test
    void getsAGroup() {
        server.then(reply(200, DIRECT_GROUP));
        GroupRead group = groups.get("team:my support");
        assertEquals("g1", group.id());
        assertEquals("team", group.groupResourceTypeKey());
        assertSent("GET " + BASE + "/direct/team%3Amy%20support", "");
    }

    @Test
    void deletesAGroup() {
        groups.delete("a b");
        assertSent("DELETE " + BASE + "/a%20b", "");
    }

    @Test
    void assignsAUser() {
        server.then(reply(200, GROUP));
        GroupWithMembers group = groups.assignUserToGroup("john@acme.com", "a b", IN_ACME);
        assertEquals(List.of("u1"), group.users());
        assertSent("PUT " + BASE + "/a%20b/users/john%40acme.com", "{\"tenant\":\"acme\"}");
    }

    @Test
    void removesAUser() {
        groups.removeUserFromGroup("john@acme.com", "a b", IN_ACME);
        assertSent("DELETE " + BASE + "/a%20b/users/john%40acme.com", "{\"tenant\":\"acme\"}");
    }

    @Test
    void listsUsers() {
        String user = "{\"id\": \"u1\", \"key\": \"john\"}";
        server.then(reply(200, page(user)), reply(200, page(user)), reply(200, page("")));
        Page<GroupUserRead> page = groups.listUsers("a b", SECOND_PAGE);
        assertEquals("john", page.items().get(0).key());
        assertEquals(1, groups.allUsers("a b", ListOptions.builder().build()).stream().count());
        assertPages("users");
    }

    @Test
    void assignsARole() {
        server.then(reply(200, GROUP));
        GroupWithMembers group = groups.assignRoleToGroup("a b", EDITOR);
        assertEquals(List.of("document:budget#editor"), group.assignedRoles());
        assertSent("POST " + BASE + "/a%20b/roles", EDITOR_JSON);
    }

    @Test
    void assignsARoleAgainAfterAnUnclearFailure() {
        server.then(reply(503, ""), StubServer.drop(), reply(200, GROUP));
        assertEquals("support", groups.assignRoleToGroup("a b", EDITOR).groupInstanceKey());
        assertEquals(3, server.requests().size());
        assertEquals(EDITOR_JSON, server.requests().get(2).body());
    }

    @Test
    void removesARole() {
        groups.removeRoleFromGroup("a b", EDITOR);
        assertSent("DELETE " + BASE + "/a%20b/roles", EDITOR_JSON);
    }

    @Test
    void listsRoles() {
        String role =
                """
                {"key": "editor", "resource": {"id": "r1", "key": "document"},
                 "resource_instance": {"id": "i1", "key": "budget"}}
                """;
        server.then(reply(200, page(role)), reply(200, page(role)), reply(200, page("")));
        GroupRoleRead read = groups.listRoles("a b", SECOND_PAGE).items().get(0);
        assertEquals("editor", read.key());
        assertEquals("document", read.resource().key());
        assertEquals("budget", read.resourceInstance().key());
        assertEquals(1, groups.allRoles("a b", ListOptions.builder().build()).stream().count());
        assertPages("roles");
    }

    @Test
    void joinsAGroup() {
        server.then(reply(200, GROUP));
        assertEquals("support", groups.joinGroup("a b", TIER_2).groupInstanceKey());
        assertSent("PUT " + BASE + "/a%20b/assign_group", "{\"group_instance_key\":\"tier 2\"}");
    }

    /** The API answers 409 to a group that is already assigned, so a second request misleads. */
    @Test
    void doesNotJoinAGroupAgainAfterAnUnclearFailure() {
        server.then(reply(503, ""), reply(200, GROUP));
        ServerException e =
                assertThrows(ServerException.class, () -> groups.joinGroup("a b", TIER_2));
        assertEquals(503, e.status());
        assertEquals(1, server.requests().size());
    }

    @Test
    void leavesAGroup() {
        groups.leaveGroup("a b", TIER_2);
        assertSent("DELETE " + BASE + "/a%20b/assign_group", "{\"group_instance_key\":\"tier 2\"}");
    }

    @Test
    void listsChildren() {
        server.then(
                reply(200, page(DIRECT_GROUP)),
                reply(200, page(DIRECT_GROUP)),
                reply(200, page("")));
        assertEquals("g1", groups.listChildren("a b", SECOND_PAGE).items().get(0).id());
        assertEquals(1, groups.allChildren("a b", ListOptions.builder().build()).stream().count());
        assertPages("children");
    }

    @Test
    void listsParents() {
        server.then(
                reply(200, page(DIRECT_GROUP)),
                reply(200, page(DIRECT_GROUP)),
                reply(200, page("")));
        assertEquals("g1", groups.listParents("a b", SECOND_PAGE).items().get(0).id());
        assertEquals(1, groups.allParents("a b", ListOptions.builder().build()).stream().count());
        assertPages("parents");
    }

    private static String page(String item) {
        return "{\"data\": [" + item + "], \"total_count\": 1, \"page_count\": 1}";
    }

    private void assertSent(String methodAndPath, String body) {
        assertEquals(1, server.requests().size());
        StubServer.Request request = server.requests().get(0);
        assertEquals(methodAndPath + " HTTP/1.1", request.line());
        assertEquals(body, request.body());
    }

    /** Checks the requests of one page, and then of all pages, of a list below a group. */
    private void assertPages(String list) {
        String path = "GET " + BASE + "/a%20b/" + list;
        assertEquals(
                List.of(
                        path + "?page=2&per_page=5 HTTP/1.1",
                        path + "?page=1&per_page=100 HTTP/1.1",
                        path + "?page=2&per_page=100 HTTP/1.1"),
                server.requests().stream().map(StubServer.Request::line).toList());
    }
}
