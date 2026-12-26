package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;
import io.permit.client.model.RelationshipTupleSummary;
import io.permit.client.model.ResourceInstanceCreate;
import io.permit.client.model.ResourceInstanceDetailedRead;
import io.permit.client.model.ResourceInstanceRead;
import io.permit.client.model.ResourceInstanceUpdate;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

class ResourceInstancesServiceTest extends RoleServiceTestBase {
    private static final String INSTANCES = "/v2/facts/p/e/resource_instances";
    private static final String BULK = "/v2/facts/p/e/bulk/resource_instances";
    private static final String FIELDS =
            """
            {"key": "doc-1", "resource": "document", "resource_id": "2", "tenant": "acme",
             "tenant_id": "3",\
            """
                    + COMMON;
    private static final String INSTANCE = FIELDS + ", \"attributes\": {}}";
    private static final String DETAILED =
            FIELDS
                    + """
                    , "attributes": {"size": 9007199254740993}, "relationships":
                    [{"subject": "folder:f1", "relation": "parent", "object": "document:doc-1"}]}\
                    """;
    private static final String NUMBERS =
            "{\"above\":9007199254740993,\"max\":9223372036854775807,"
                    + "\"min\":-9223372036854775808,\"price\":12.3,"
                    + "\"ratio\":0.12345678901234568}";

    private static Map<String, Object> numbers() {
        Map<String, Object> numbers = new LinkedHashMap<>();
        numbers.put("above", 9007199254740993L);
        numbers.put("max", Long.MAX_VALUE);
        numbers.put("min", Long.MIN_VALUE);
        numbers.put("price", new BigDecimal("12.3"));
        numbers.put("ratio", new BigDecimal("0.12345678901234568"));
        return numbers;
    }

    private Permit viaPdp() {
        return Permit.builder()
                .apiKey("canary-canary-canary")
                .pdpUrl(server.url())
                .factsViaPdp(true)
                .build();
    }

    @Test
    void lists() {
        server.then(reply(200, "[" + INSTANCE + "]"));
        ResourceInstanceListOptions options =
                ResourceInstanceListOptions.builder()
                        .tenant("a b")
                        .resource("document")
                        .search(List.of("doc-1", "c&d"))
                        .page(ListOptions.builder().page(2).perPage(5).build())
                        .build();
        Page<ResourceInstanceRead> page = permit.resourceInstances().list(options);
        assertEquals("doc-1", page.items().get(0).key());
        assertSent(
                "GET "
                        + INSTANCES
                        + "?tenant=a%20b&resource=document&search=doc-1&search=c%26d"
                        + "&page=2&per_page=5",
                "");
    }

    @Test
    void refusesABlankFilter() {
        ResourceInstanceListOptions.Builder options = ResourceInstanceListOptions.builder();
        assertThrows(IllegalArgumentException.class, () -> options.tenant(""));
        assertThrows(IllegalArgumentException.class, () -> options.resource(" "));
        assertThrows(IllegalArgumentException.class, () -> options.search(List.of("doc-1", "")));
    }

    @Test
    void readsAll() {
        server.then(reply(200, "[" + INSTANCE + "]"), reply(200, "[]"));
        ResourceInstanceListOptions options =
                ResourceInstanceListOptions.builder().tenant("acme").build();
        List<String> keys =
                permit.resourceInstances().all(options).stream()
                        .map(ResourceInstanceRead::key)
                        .toList();
        assertEquals(List.of("doc-1"), keys);
        assertRequest(0, "GET " + INSTANCES + "?tenant=acme&page=1&per_page=100", "");
        assertRequest(1, "GET " + INSTANCES + "?tenant=acme&page=2&per_page=100", "");
    }

    @Test
    void listsDetailed() {
        server.then(reply(200, "{\"data\": [" + DETAILED + "], \"total_count\": 1}"));
        ResourceInstanceListOptions options =
                ResourceInstanceListOptions.builder().search(List.of("doc-1")).build();
        Page<ResourceInstanceDetailedRead> page = permit.resourceInstances().listDetailed(options);
        ResourceInstanceDetailedRead instance = page.items().get(0);
        assertEquals(Map.of("size", 9007199254740993L), instance.attributes());
        RelationshipTupleSummary relationship = instance.relationships().get(0);
        assertEquals("folder:f1", relationship.subject());
        assertEquals("parent", relationship.relation());
        assertEquals("document:doc-1", relationship.objectKey());
        assertSent("GET " + INSTANCES + "/detailed?search=doc-1&page=1", "");
    }

    @Test
    void readsAllDetailed() {
        server.then(reply(200, "{\"data\": [" + DETAILED + "]}"), reply(200, "{\"data\": []}"));
        ResourceInstanceListOptions options = ResourceInstanceListOptions.builder().build();
        assertEquals(1, permit.resourceInstances().allDetailed(options).stream().count());
        assertRequest(0, "GET " + INSTANCES + "/detailed?page=1&per_page=100", "");
        assertRequest(1, "GET " + INSTANCES + "/detailed?page=2&per_page=100", "");
    }

    @Test
    void gets() {
        server.then(reply(200, INSTANCE));
        assertEquals("doc-1", permit.resourceInstances().get("document:a b").key());
        assertSent("GET " + INSTANCES + "/document%3Aa%20b", "");
    }

    @Test
    void refusesTheKeyThatLeadsToTheDetailedList() {
        try (Permit viaPdp = viaPdp()) {
            for (Permit client : List.of(permit, viaPdp)) {
                String message =
                        assertThrows(
                                        IllegalArgumentException.class,
                                        () -> client.resourceInstances().get("detailed"))
                                .getMessage();
                assertTrue(message.contains("document:detailed"), message);
            }
        }
        assertEquals(List.of(), server.requests());
        server.then(reply(200, INSTANCE), reply(204, ""));
        permit.resourceInstances().get("document:detailed");
        permit.resourceInstances().delete("detailed");
        assertRequest(0, "GET " + INSTANCES + "/document%3Adetailed", "");
        assertRequest(1, "DELETE " + INSTANCES + "/detailed", "");
    }

    @Test
    void createsWithExactNumbers() {
        server.then(reply(200, FIELDS + ", \"attributes\": " + NUMBERS + "}"));
        ResourceInstanceCreate instance =
                ResourceInstanceCreate.builder("doc-1", "document", "acme")
                        .attributes(numbers())
                        .build();
        ResourceInstanceRead created = permit.resourceInstances().create(instance);
        assertEquals(numbers(), created.attributes());
        assertSent(
                "POST " + INSTANCES,
                "{\"attributes\":"
                        + NUMBERS
                        + ",\"key\":\"doc-1\",\"resource\":\"document\",\"tenant\":\"acme\"}");
    }

    @Test
    void updatesWithExactNumbers() {
        server.then(reply(200, FIELDS + ", \"attributes\": " + NUMBERS + "}"));
        ResourceInstanceUpdate update =
                ResourceInstanceUpdate.builder().attributes(numbers()).build();
        ResourceInstanceRead updated = permit.resourceInstances().update("document:a b", update);
        assertEquals(numbers(), updated.attributes());
        assertSent("PATCH " + INSTANCES + "/document%3Aa%20b", "{\"attributes\":" + NUMBERS + "}");
    }

    @Test
    void clearsAttributes() {
        server.then(reply(200, INSTANCE));
        ResourceInstanceUpdate update = ResourceInstanceUpdate.builder().clearAttributes().build();
        assertEquals(Map.of(), permit.resourceInstances().update("1", update).attributes());
        assertSent("PATCH " + INSTANCES + "/1", "{\"attributes\":null}");
    }

    @Test
    void deletes() {
        server.then(reply(204, ""));
        permit.resourceInstances().delete("document:a b");
        assertSent("DELETE " + INSTANCES + "/document%3Aa%20b", "");
    }

    @Test
    void replacesInBulk() {
        server.then(reply(200, "{}"));
        permit.resourceInstances()
                .bulkReplace(
                        List.of(
                                ResourceInstanceCreate.builder("doc-1", "document", "acme")
                                        .attributes(numbers())
                                        .build(),
                                ResourceInstanceCreate.builder("f1", "folder", "acme").build()));
        assertSent(
                "PUT " + BULK,
                "{\"operations\":[{\"attributes\":"
                        + NUMBERS
                        + ",\"key\":\"doc-1\",\"resource\":\"document\",\"tenant\":\"acme\"},"
                        + "{\"key\":\"f1\",\"resource\":\"folder\",\"tenant\":\"acme\"}]}");
    }

    @Test
    void deletesInBulk() {
        server.then(reply(200, "{}"));
        permit.resourceInstances().bulkDelete(List.of("document:doc-1", "folder:f1"));
        assertSent("DELETE " + BULK, "{\"idents\":[\"document:doc-1\",\"folder:f1\"]}");
    }

    @Test
    void waitsThroughThePdp() {
        server.then(reply(200, INSTANCE), reply(200, INSTANCE), reply(200, "{}"));
        try (Permit client = viaPdp()) {
            ResourceInstancesService instances = client.resourceInstances();
            ResourceInstancesService waiting = instances.waitForSync(Duration.ofSeconds(5));
            waiting.create(ResourceInstanceCreate.builder("doc-1", "document", "acme").build());
            instances
                    .waitForSync(Duration.ofSeconds(2), SyncPolicy.FAIL)
                    .update("document:a b", ResourceInstanceUpdate.builder().build());
            instances.bulkDelete(List.of("document:doc-1"));
            assertThrows(IllegalStateException.class, () -> waiting.get("document:doc-1"));
        }
        List<StubServer.Request> requests = server.requests();
        assertEquals(3, requests.size());
        assertRequest(
                0,
                "POST /facts/resource_instances",
                "{\"key\":\"doc-1\",\"resource\":\"document\",\"tenant\":\"acme\"}");
        assertEquals("5", requests.get(0).headers().get("X-Wait-Timeout"));
        assertRequest(1, "PATCH /facts/resource_instances/document%3Aa%20b", "{}");
        assertEquals("2", requests.get(1).headers().get("X-Wait-Timeout"));
        assertEquals("fail", requests.get(1).headers().get("X-Timeout-Policy"));
        assertRequest(
                2, "DELETE /facts/bulk/resource_instances", "{\"idents\":[\"document:doc-1\"]}");
        assertNull(requests.get(2).headers().get("X-Wait-Timeout"));
    }
}
