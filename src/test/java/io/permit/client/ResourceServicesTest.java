package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;
import io.permit.client.model.ActionBlockEditable;
import io.permit.client.model.AttributeBlockEditable;
import io.permit.client.model.AttributeType;
import io.permit.client.model.RelationCreate;
import io.permit.client.model.RelationRead;
import io.permit.client.model.ResourceActionCreate;
import io.permit.client.model.ResourceActionGroupCreate;
import io.permit.client.model.ResourceActionGroupRead;
import io.permit.client.model.ResourceActionGroupUpdate;
import io.permit.client.model.ResourceActionRead;
import io.permit.client.model.ResourceActionUpdate;
import io.permit.client.model.ResourceAttributeCreate;
import io.permit.client.model.ResourceAttributeRead;
import io.permit.client.model.ResourceAttributeUpdate;
import io.permit.client.model.ResourceCreate;
import io.permit.client.model.ResourceRead;
import io.permit.client.model.ResourceReplace;
import io.permit.client.model.ResourceUpdate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** The services for resources and for their actions, action groups, attributes and relations. */
@Timeout(60)
class ResourceServicesTest {
    private static final String RESOURCES = "/v2/schema/p/e/resources";
    private static final String ID = "35e2a6ea1d3942bd8af03cfed98eb156";
    private static final ListOptions SECOND_PAGE = ListOptions.builder().page(2).perPage(5).build();
    private static final ListOptions FIRST_PAGE = ListOptions.builder().build();

    /** The API writes IDs without dashes. */
    private static final String COMMON =
            """
            "id": "35e2a6ea1d3942bd8af03cfed98eb156", "organization_id": "o", "project_id": "p",
            "environment_id": "e", "created_at": "2026-12-22T18:33:40+00:00",
            "updated_at": "2026-12-22T18:33:40+00:00"
            """;

    private static final String RESOURCE =
            """
            {"key": "doc", "name": "Document", "urn": null,
             "actions": {"read": {"id": "35e2a6ea1d3942bd8af03cfed98eb157", "name": "Read"}},
             "attributes": {"owner": {"id": "35e2a6ea1d3942bd8af03cfed98eb158", "type": "object"}},
             "relations": {"parent": {"resource": "folder", "resource_id": "f"}},
             "action_groups": {"editing": ["read"]}, %s}
            """
                    .formatted(COMMON);

    private static final String ACTION =
            """
            {"key": "read", "name": "Read", "permission_name": "doc:read", "resource_id": "d", %s}
            """
                    .formatted(COMMON);

    private static final String GROUP =
            """
            {"key": "editing", "name": "Editing", "actions": ["read", "write"],
             "resource_id": "35e2a6ea1d3942bd8af03cfed98eb159", %s}
            """
                    .formatted(COMMON);

    private static final String RELATION =
            """
            {"key": "parent", "name": "Parent", "subject_resource": "folder",
             "subject_resource_id": "f", "object_resource": "doc", "object_resource_id": "d", %s}
            """
                    .formatted(COMMON);

    private StubServer server;
    private Permit permit;

    private static String attribute(String type) {
        return """
        {"key": "owner", "type": "%s", "built_in": false, "resource_id": "d",
         "resource_key": "doc", %s}
        """
                .formatted(type, COMMON);
    }

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, "[]"));
        permit =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .apiUrl(server.url())
                        .scope("p", "e")
                        .build();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    /** Checks the only request since the last check. */
    private void assertSent(String method, String target, String body) {
        List<StubServer.Request> requests = server.requests();
        assertEquals(1, requests.size());
        assertEquals(method + " " + RESOURCES + target + " HTTP/1.1", requests.get(0).line());
        assertEquals(body, requests.get(0).body());
    }

    private void assertAllRead(String target) {
        assertEquals(
                List.of(
                        "GET " + RESOURCES + target + "page=1&per_page=100 HTTP/1.1",
                        "GET " + RESOURCES + target + "page=2&per_page=100 HTTP/1.1"),
                server.requests().stream().map(StubServer.Request::line).toList());
    }

    @Test
    void listsResources() {
        server.then(reply(200, "[" + RESOURCE + "]"));
        Page<ResourceRead> page =
                permit.resources().list(ResourceListOptions.builder().page(SECOND_PAGE).build());
        assertEquals("doc", page.items().get(0).key());
        assertNull(page.totalCount());
        assertSent("GET", "?page=2&per_page=5", "");
    }

    @Test
    void filtersResources() {
        String reply = "{\"data\": [" + RESOURCE + "], \"total_count\": 6, \"page_count\": 2}";
        server.then(reply(200, reply));
        ResourceListOptions options =
                ResourceListOptions.builder()
                        .search("a b&c")
                        .includeBuiltIn(true)
                        .includeTotalCount(true)
                        .build();
        Page<ResourceRead> page = permit.resources().list(options);
        assertEquals(ID, page.items().get(0).id());
        assertEquals(6, page.totalCount());
        assertSent(
                "GET",
                "?search=a%20b%26c&include_built_in=true&include_total_count=true&page=1",
                "");
    }

    @Test
    void readsAllResourcesWithTheirFilters() {
        server.then(reply(200, "[" + RESOURCE + "]"));
        ResourceListOptions options =
                ResourceListOptions.builder().search("doc").attributeEquals("owner", true).build();
        assertEquals(1, permit.resources().all(options).stream().count());
        assertAllRead("?search=doc&attr_owner=true&");
    }

    @Test
    void getsAResource() {
        server.then(reply(200, RESOURCE));
        ResourceRead resource = permit.resources().get("a b");
        assertEquals(ID, resource.id());
        assertEquals("Read", resource.actions().get("read").name());
        assertEquals(AttributeType.OBJECT, resource.attributes().get("owner").type());
        assertEquals("folder", resource.relations().get("parent").resource());
        assertEquals(Map.of("editing", List.of("read")), resource.actionGroups());
        assertSent("GET", "/a%20b", "");
    }

    @Test
    void createsAResource() {
        server.then(reply(200, RESOURCE));
        ResourceCreate create =
                ResourceCreate.builder(
                                "doc",
                                "Document",
                                Map.of("read", ActionBlockEditable.builder().build()))
                        .attributes(
                                Map.of(
                                        "owner",
                                        AttributeBlockEditable.builder(AttributeType.OBJECT)
                                                .build()))
                        .relations(Map.of("parent", "folder"))
                        .build();
        assertEquals("doc", permit.resources().create(create).key());
        assertSent(
                "POST",
                "",
                "{\"actions\":{\"read\":{}},\"attributes\":{\"owner\":{\"type\":\"object\"}},"
                        + "\"key\":\"doc\",\"name\":\"Document\","
                        + "\"relations\":{\"parent\":\"folder\"}}");
    }

    @Test
    void updatesAResource() {
        server.then(reply(200, RESOURCE));
        ResourceUpdate update = ResourceUpdate.builder().name("New").clearDescription().build();
        assertEquals("doc", permit.resources().update("a b", update).key());
        assertSent("PATCH", "/a%20b", "{\"description\":null,\"name\":\"New\"}");
    }

    @Test
    void replacesAResource() {
        server.then(reply(200, RESOURCE));
        ResourceReplace replacement = ResourceReplace.builder("Document", Map.of()).build();
        assertEquals("doc", permit.resources().replace("a b", replacement).key());
        assertSent("PUT", "/a%20b", "{\"actions\":{},\"name\":\"Document\"}");
    }

    @Test
    void deletesAResource() {
        server.then(reply(204, ""));
        permit.resources().delete("a b");
        assertSent("DELETE", "/a%20b", "");
    }

    @Test
    void listsActions() {
        server.then(reply(200, "[" + ACTION + "]"));
        Page<ResourceActionRead> page =
                permit.resourceActions()
                        .list(
                                "a b",
                                ResourceActionListOptions.builder()
                                        .page(SECOND_PAGE)
                                        .attributeEquals("risk", 1)
                                        .build());
        assertEquals("doc:read", page.items().get(0).permissionName());
        assertSent("GET", "/a%20b/actions?attr_risk=1&page=2&per_page=5", "");
    }

    @Test
    void readsAllActions() {
        server.then(reply(200, "[" + ACTION + "]"));
        ResourceActionListOptions options =
                ResourceActionListOptions.builder().attributeEquals("risk", 1).build();
        assertEquals(1, permit.resourceActions().all("a b", options).stream().count());
        assertAllRead("/a%20b/actions?attr_risk=1&");
    }

    @Test
    void getsAnAction() {
        server.then(reply(200, ACTION));
        assertEquals(ID, permit.resourceActions().get("a b", "read:all?").id());
        assertSent("GET", "/a%20b/actions/read%3Aall%3F", "");
    }

    @Test
    void createsAnAction() {
        server.then(reply(200, ACTION));
        ResourceActionCreate create =
                ResourceActionCreate.builder("read", "Read").attributes(Map.of("risk", 1)).build();
        assertEquals("read", permit.resourceActions().create("a b", create).key());
        assertSent(
                "POST",
                "/a%20b/actions",
                "{\"attributes\":{\"risk\":1},\"key\":\"read\",\"name\":\"Read\"}");
    }

    @Test
    void updatesAnAction() {
        server.then(reply(200, ACTION));
        ResourceActionUpdate update = ResourceActionUpdate.builder().clearAttributes().build();
        assertEquals("read", permit.resourceActions().update("a b", "c d", update).key());
        assertSent("PATCH", "/a%20b/actions/c%20d", "{\"attributes\":null}");
    }

    @Test
    void deletesAnAction() {
        server.then(reply(204, ""));
        permit.resourceActions().delete("a b", "c d");
        assertSent("DELETE", "/a%20b/actions/c%20d", "");
    }

    @Test
    void listsActionGroups() {
        server.then(reply(200, "[" + GROUP + "]"));
        Page<ResourceActionGroupRead> page =
                permit.resourceActionGroups()
                        .list(
                                "a b",
                                ResourceActionGroupListOptions.builder()
                                        .page(SECOND_PAGE)
                                        .attributeEquals("risk", 1)
                                        .build());
        assertEquals(List.of("read", "write"), page.items().get(0).actions());
        assertSent("GET", "/a%20b/action_groups?attr_risk=1&page=2&per_page=5", "");
    }

    @Test
    void readsAllActionGroups() {
        server.then(reply(200, "[" + GROUP + "]"));
        ResourceActionGroupListOptions options =
                ResourceActionGroupListOptions.builder().attributeEquals("risk", 1).build();
        assertEquals(1, permit.resourceActionGroups().all("a b", options).stream().count());
        assertAllRead("/a%20b/action_groups?attr_risk=1&");
    }

    @Test
    void getsAnActionGroupWithTheIdsOfTheApi() {
        server.then(reply(200, GROUP));
        ResourceActionGroupRead group = permit.resourceActionGroups().get("a b", "c d");
        assertEquals(ID, group.id());
        assertEquals("35e2a6ea1d3942bd8af03cfed98eb159", group.resourceId());
        assertSent("GET", "/a%20b/action_groups/c%20d", "");
    }

    @Test
    void createsAnActionGroup() {
        server.then(reply(200, GROUP));
        ResourceActionGroupCreate create =
                ResourceActionGroupCreate.builder("editing", "Editing")
                        .actions(List.of("read", "write"))
                        .build();
        assertEquals("editing", permit.resourceActionGroups().create("a b", create).key());
        assertSent(
                "POST",
                "/a%20b/action_groups",
                "{\"actions\":[\"read\",\"write\"],\"key\":\"editing\",\"name\":\"Editing\"}");
    }

    @Test
    void updatesAnActionGroup() {
        server.then(reply(200, GROUP));
        ResourceActionGroupUpdate update =
                ResourceActionGroupUpdate.builder().actions(List.of("read")).build();
        assertEquals("editing", permit.resourceActionGroups().update("a b", "c d", update).key());
        assertSent("PATCH", "/a%20b/action_groups/c%20d", "{\"actions\":[\"read\"]}");
    }

    @Test
    void deletesAnActionGroup() {
        server.then(reply(204, ""));
        permit.resourceActionGroups().delete("a b", "c d");
        assertSent("DELETE", "/a%20b/action_groups/c%20d", "");
    }

    @Test
    void listsAttributes() {
        server.then(reply(200, "[" + attribute("number") + "]"));
        Page<ResourceAttributeRead> page = permit.resourceAttributes().list("a b", SECOND_PAGE);
        assertEquals(AttributeType.NUMBER, page.items().get(0).type());
        assertSent("GET", "/a%20b/attributes?page=2&per_page=5", "");
    }

    @Test
    void readsAllAttributes() {
        server.then(reply(200, "[" + attribute("number") + "]"));
        assertEquals(1, permit.resourceAttributes().all("a b", FIRST_PAGE).stream().count());
        assertAllRead("/a%20b/attributes?");
    }

    @ParameterizedTest
    @ValueSource(strings = {"object", "object_array", "a_type_of_a_later_api"})
    void getsAnAttributeOfAnyType(String type) {
        server.then(reply(200, attribute(type)));
        ResourceAttributeRead attribute = permit.resourceAttributes().get("a b", "c d");
        assertEquals(type, attribute.type().value());
        assertEquals(type.startsWith("object"), attribute.type().isKnown());
        assertFalse(attribute.builtIn());
        assertSent("GET", "/a%20b/attributes/c%20d", "");
    }

    @Test
    void createsAnAttribute() {
        server.then(reply(200, attribute("object_array")));
        ResourceAttributeCreate create =
                ResourceAttributeCreate.builder("owner", AttributeType.OBJECT_ARRAY).build();
        assertEquals("owner", permit.resourceAttributes().create("a b", create).key());
        assertSent("POST", "/a%20b/attributes", "{\"key\":\"owner\",\"type\":\"object_array\"}");
    }

    @Test
    void updatesAnAttribute() {
        server.then(reply(200, attribute("json")));
        ResourceAttributeUpdate update =
                ResourceAttributeUpdate.builder().type(AttributeType.JSON).build();
        assertEquals("owner", permit.resourceAttributes().update("a b", "c d", update).key());
        assertSent("PATCH", "/a%20b/attributes/c%20d", "{\"type\":\"json\"}");
    }

    @Test
    void deletesAnAttribute() {
        server.then(reply(204, ""));
        permit.resourceAttributes().delete("a b", "c d");
        assertSent("DELETE", "/a%20b/attributes/c%20d", "");
    }

    @Test
    void listsRelationsFromAPage() {
        String reply = "{\"data\": [" + RELATION + "], \"total_count\": 6, \"page_count\": 2}";
        server.then(reply(200, reply));
        Page<RelationRead> page = permit.resourceRelations().list("a b", SECOND_PAGE);
        assertEquals("folder", page.items().get(0).subjectResource());
        assertEquals(6, page.totalCount());
        assertSent("GET", "/a%20b/relations?page=2&per_page=5", "");
    }

    @Test
    void readsAllRelations() {
        server.then(
                reply(200, "{\"data\": [" + RELATION + "], \"total_count\": 1, \"page_count\": 1}"),
                reply(200, "{\"data\": [], \"total_count\": 1, \"page_count\": 0}"));
        assertEquals(1, permit.resourceRelations().all("a b", FIRST_PAGE).stream().count());
        assertAllRead("/a%20b/relations?");
    }

    @Test
    void getsARelation() {
        server.then(reply(200, RELATION));
        assertEquals("doc", permit.resourceRelations().get("a b", "c d").objectResource());
        assertSent("GET", "/a%20b/relations/c%20d", "");
    }

    @Test
    void createsARelation() {
        server.then(reply(200, RELATION));
        RelationCreate create = RelationCreate.builder("parent", "Parent", "folder").build();
        assertEquals("parent", permit.resourceRelations().create("a b", create).key());
        assertSent(
                "POST",
                "/a%20b/relations",
                "{\"key\":\"parent\",\"name\":\"Parent\",\"subject_resource\":\"folder\"}");
    }

    @Test
    void deletesARelation() {
        server.then(reply(204, ""));
        permit.resourceRelations().delete("a b", "c d");
        assertSent("DELETE", "/a%20b/relations/c%20d", "");
    }

    @Test
    void refusesAKeyThatNamesAnotherObject() {
        List<Executable> calls =
                List.of(
                        () -> permit.resources().delete("doc/actions/read"),
                        () -> permit.resourceActions().delete("doc", ".."),
                        () -> permit.resourceActionGroups().delete("doc", ""),
                        () -> permit.resourceAttributes().delete("a/b", "owner"),
                        () -> permit.resourceRelations().delete("doc", "a/b"));
        for (Executable call : calls) assertThrows(IllegalArgumentException.class, call);
        assertTrue(server.requests().isEmpty());
    }
}
