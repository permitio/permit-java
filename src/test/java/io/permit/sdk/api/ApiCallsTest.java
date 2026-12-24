package io.permit.sdk.api;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import io.permit.sdk.Permit;
import io.permit.sdk.PermitConfig;
import io.permit.sdk.WireServer;
import io.permit.sdk.openapi.models.AttributeType;
import io.permit.sdk.openapi.models.Attributes;
import io.permit.sdk.openapi.models.DerivedRoleSettings;
import io.permit.sdk.openapi.models.RelationRead;
import io.permit.sdk.openapi.models.ResourceActionGroupRead;
import io.permit.sdk.openapi.models.ResourceAttributeCreate;
import io.permit.sdk.openapi.models.ResourceInstanceUpdate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

class ApiCallsTest {
    private WireServer server;

    @BeforeEach
    void start() throws IOException {
        server = new WireServer();
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private ApiClient api() {
        return new Permit(server.config().build()).api;
    }

    @Test
    void relationsAreReadFromThePage() throws Exception {
        server.response =
                "{\"data\":[{\"key\":\"parent\"},{\"key\":\"owner\"}],"
                        + "\"total_count\":2,\"page_count\":1}";
        RelationRead[] relations = api().resourceRelations.list("document", 2, 50);
        assertEquals(2, relations.length);
        assertEquals("parent", relations[0].key);
        assertEquals("owner", relations[1].key);
        assertEquals("GET", server.only().method());
        assertEquals(
                "/v2/schema/project/env/resources/document/relations?page=2&per_page=50",
                server.only().target());
    }

    @Test
    void anEmptyPageHasNoRelations() throws Exception {
        server.response = "{\"data\":[],\"total_count\":0,\"page_count\":0}";
        assertEquals(0, api().resourceRelations.list("document").length);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "null", "{\"data\":null}"})
    void aPageWithoutDataIsAnError(String reply) {
        server.response = reply;
        assertThrows(IOException.class, () -> api().resourceRelations.list("document"));
    }

    @Test
    void derivationConditionsArePut() throws Exception {
        server.response = "{\"no_direct_roles_on_object\":true}";
        DerivedRoleSettings settings = new DerivedRoleSettings().withNoDirectRolesOnObject(true);
        DerivedRoleSettings updated =
                api().resourceRoles.updateRoleDerivationConditions("document", "editor", settings);
        assertEquals("PUT", server.only().method());
        assertEquals(
                "/v2/schema/project/env/resources/document/roles/editor/implicit_grants/conditions",
                server.only().target());
        assertEquals("{\"no_direct_roles_on_object\":true}", server.only().body());
        assertTrue(updated.noDirectRolesOnObject);
    }

    private String sentAttributes(Attributes attributes) throws Exception {
        server.requests.clear();
        api().resourceInstances
                .update("document:plan", new ResourceInstanceUpdate().withAttributes(attributes));
        assertEquals("PATCH", server.only().method());
        return JsonParser.parseString(server.only().body())
                .getAsJsonObject()
                .get("attributes")
                .toString();
    }

    @Test
    void instanceUpdatesSendAttributes() throws Exception {
        Attributes attributes =
                new Attributes()
                        .withAdditionalProperty("department", "finance")
                        .withAdditionalProperty("serial", 9007199254740993L)
                        .withAdditionalProperty("ratio", 0.5)
                        .withAdditionalProperty("tags", List.of("a", "b"))
                        .withAdditionalProperty("owner", Map.of("active", true));
        String sent = sentAttributes(attributes);
        assertEquals(
                "{\"department\":\"finance\",\"serial\":9007199254740993,\"ratio\":0.5,"
                        + "\"tags\":[\"a\",\"b\"],\"owner\":{\"active\":true}}",
                sent);
        Attributes read = new Gson().fromJson(sent, Attributes.class);
        assertEquals(attributes.getAdditionalProperties(), read.getAdditionalProperties());
        assertEquals(sent, new Gson().toJson(read));
    }

    @Test
    void emptyAttributesAreStillSentAsAnObject() throws Exception {
        assertEquals("{}", sentAttributes(new Attributes()));
    }

    /** Before 2.3.0, a subclass was the only way to send attributes. */
    static class DocumentAttributes extends Attributes {
        String department = "finance";
    }

    @Test
    void attributeSubclassesStillSendTheirFields() throws Exception {
        assertEquals("{\"department\":\"finance\"}", sentAttributes(new DocumentAttributes()));
        assertEquals(
                "{\"department\":\"finance\",\"level\":3}",
                sentAttributes(new DocumentAttributes().withAdditionalProperty("level", 3)));
    }

    /** An action group as the API sends it, with ids of 32 digits. */
    private static String actionGroup(String id) {
        return "{\"key\":\"editing\",\"name\":\"Editing\",\"actions\":[\"read\"],"
                + ("\"id\":" + id + ",\"organization_id\":\"ffbc5d481d3942bd8af03cfed98eb156\",")
                + "\"project_id\":\"ffbc5d481d3942bd8af03cfed98eb157\","
                + "\"environment_id\":\"ffbc5d481d3942bd8af03cfed98eb158\","
                + "\"resource_id\":\"ffbc5d481d3942bd8af03cfed98eb159\","
                + "\"created_at\":\"2026-12-22T20:00:01+00:00\","
                + "\"updated_at\":\"2026-12-22T20:00:01.123456+00:00\"}";
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "35e2a6ea1d3942bd8af03cfed98eb156",
                "35e2a6ea-1d39-42bd-8af0-3cfed98eb156",
                "35E2A6EA1D3942BD8AF03CFED98EB156"
            })
    void actionGroupsAreRead(String id) throws Exception {
        server.response = actionGroup("\"" + id + "\"");
        ResourceActionGroupRead group = api().resourceActionGroups.get("document", "editing");
        assertEquals(UUID.fromString("35e2a6ea-1d39-42bd-8af0-3cfed98eb156"), group.id);
        assertEquals("ffbc5d48-1d39-42bd-8af0-3cfed98eb156", group.organizationId.toString());
        assertEquals("ffbc5d48-1d39-42bd-8af0-3cfed98eb157", group.projectId.toString());
        assertEquals("ffbc5d48-1d39-42bd-8af0-3cfed98eb158", group.environmentId.toString());
        assertEquals("ffbc5d48-1d39-42bd-8af0-3cfed98eb159", group.resourceId.toString());
        assertEquals(1_123, group.updatedAt.getTime() % 60_000);
        server.response = "[" + server.response + "]";
        assertEquals(group.id, api().resourceActionGroups.list("document")[0].id);
        assertTrue(
                new Gson()
                        .toJson(group)
                        .contains("\"id\":\"35e2a6ea-1d39-42bd-8af0-3cfed98eb156\""));
    }

    @Test
    void anActionGroupWithoutAnIdHasNone() throws Exception {
        server.response = actionGroup("null");
        assertNull(api().resourceActionGroups.get("document", "editing").id);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"\"",
                "\"editing\"",
                "\"1-1-1-1-1\"",
                "\"35e2a6ea1d3942bd8af03cfed98eb15\"",
                "\"35e2a6ea1d3942bd8af03cfed98eb1567\"",
                "\"35e2a6ea1d3942bd8af03cfed98eb15g\"",
                "\"35e2a6ea1d39-42bd-8af0-3cfed98eb156\"",
                "35",
                "true",
                "{}"
            })
    void otherActionGroupIdsAreErrors(String id) {
        server.response = actionGroup(id);
        JsonParseException refused =
                assertThrows(
                        JsonParseException.class,
                        () -> api().resourceActionGroups.get("document", "editing"));
        assertTrue(refused.getMessage().contains("$.id"), refused.getMessage());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "bool",
                "number",
                "string",
                "time",
                "array",
                "json",
                "object",
                "object_array"
            })
    void attributeTypesAreReadAndSent(String type) throws Exception {
        String attribute = "{\"key\":\"owner\",\"type\":\"" + type + "\"}";
        server.response = attribute;
        AttributeType read = api().resourceAttributes.get("document", "owner").type;
        assertEquals(AttributeType.fromValue(type), read);
        api().resourceAttributes.create("document", new ResourceAttributeCreate("owner", read));
        assertEquals(attribute, server.requests.get(1).body());
        server.response = "{\"key\":\"document\",\"attributes\":{\"owner\":" + attribute + "}}";
        assertEquals(read, api().resources.get("document").attributes.get("owner").type);
    }

    private static int readTimeout(PermitConfig.Builder config) {
        return new Permit(config.build()).api.users.client.readTimeoutMillis();
    }

    @Test
    void theReadTimeoutCoversTheFactsWait() {
        assertEquals(10_000, readTimeout(server.config()));
        assertEquals(10_000, readTimeout(server.config().withFactsSyncTimeout(12)));
        PermitConfig.Builder proxied = server.config().withProxyFactsViaPdp(true);
        assertEquals(20_000, readTimeout(proxied));
        assertEquals(22_000, readTimeout(proxied.withFactsSyncTimeout(12)));
        assertEquals(10_000, readTimeout(proxied.withFactsSyncTimeout(0)));
        assertEquals(10_000, readTimeout(proxied.withFactsSyncTimeout(-1)));
        assertEquals(
                Integer.MAX_VALUE, readTimeout(proxied.withFactsSyncTimeout(Integer.MAX_VALUE)));
    }

    /** Scales the ten second base timeout down to one second, with a wait of one second. */
    @Test
    void aReplyThatTakesLongerThanTheBaseTimeoutArrivesWithinTheFactsWait() throws Exception {
        server.response = "{\"key\":\"alice\"}";
        server.delayMillis = 1_400;
        Duration base = Duration.ofSeconds(1);
        PermitConfig waiting =
                server.config().withProxyFactsViaPdp(true).withFactsSyncTimeout(1).build();
        assertEquals("alice", new ApiClient(waiting, base).users.get("alice").key);
        PermitConfig direct = server.config().build();
        assertThrows(
                SocketTimeoutException.class, () -> new ApiClient(direct, base).users.get("alice"));
    }
}
