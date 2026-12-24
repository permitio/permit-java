package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.permit.client.model.AttributeType;
import io.permit.client.model.ResourceAttributeCreate;
import io.permit.client.model.ResourceAttributeRead;
import io.permit.client.model.ResourceAttributeUpdate;

import org.junit.jupiter.api.Test;

import java.util.List;

class UserAttributesServiceTest extends RoleServiceTestBase {
    private static final String ATTRIBUTES = "/v2/schema/p/e/users/attributes";
    private static final String ATTRIBUTE =
            "{\"key\": \"age\", \"type\": \"number\", \"resource_id\": \"2\", "
                    + "\"resource_key\": \"__user\", \"built_in\": false, "
                    + COMMON
                    + "}";

    @Test
    void lists() {
        server.then(reply(200, "[" + ATTRIBUTE + "]"));
        ListOptions options = ListOptions.builder().page(2).perPage(5).build();
        assertEquals("age", permit.userAttributes().list(options).items().get(0).key());
        assertSent("GET " + ATTRIBUTES + "?page=2&per_page=5", "");
    }

    @Test
    void readsAll() {
        server.then(reply(200, "[" + ATTRIBUTE + "]"), reply(200, "[]"));
        List<String> keys =
                permit.userAttributes().all(ListOptions.DEFAULT).stream()
                        .map(ResourceAttributeRead::key)
                        .toList();
        assertEquals(List.of("age"), keys);
        assertRequest(0, "GET " + ATTRIBUTES + "?page=1&per_page=100", "");
    }

    @Test
    void gets() {
        server.then(reply(200, ATTRIBUTE));
        assertEquals("age", permit.userAttributes().get("a b").key());
        assertSent("GET " + ATTRIBUTES + "/a%20b", "");
    }

    @Test
    void creates() {
        server.then(reply(200, ATTRIBUTE));
        ResourceAttributeCreate attribute =
                ResourceAttributeCreate.builder("age", AttributeType.NUMBER).build();
        assertEquals("age", permit.userAttributes().create(attribute).key());
        assertSent("POST " + ATTRIBUTES, "{\"key\":\"age\",\"type\":\"number\"}");
    }

    @Test
    void updates() {
        server.then(reply(200, ATTRIBUTE));
        ResourceAttributeUpdate update =
                ResourceAttributeUpdate.builder().description("years").build();
        assertEquals("age", permit.userAttributes().update("a b", update).key());
        assertSent("PATCH " + ATTRIBUTES + "/a%20b", "{\"description\":\"years\"}");
    }

    @Test
    void deletes() {
        server.then(reply(204, ""));
        permit.userAttributes().delete("a b");
        assertSent("DELETE " + ATTRIBUTES + "/a%20b", "");
    }
}
