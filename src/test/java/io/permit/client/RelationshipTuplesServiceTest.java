package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.permit.client.internal.StubServer;
import io.permit.client.model.RelationSummary;
import io.permit.client.model.RelationshipTupleCreate;
import io.permit.client.model.RelationshipTupleDelete;
import io.permit.client.model.RelationshipTupleDetailedRead;
import io.permit.client.model.RelationshipTupleRead;
import io.permit.client.model.ResourceInstanceSummary;
import io.permit.client.model.TenantSummary;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

class RelationshipTuplesServiceTest extends RoleServiceTestBase {
    private static final String TUPLES = "/v2/facts/p/e/relationship_tuples";
    private static final String FIELDS =
            """
            {"subject": "folder:f1", "relation": "parent", "object": "document:doc-1",
             "tenant": "acme", "subject_id": "2", "relation_id": "3", "object_id": "4",
             "tenant_id": "5",\
            """
                    + COMMON;
    private static final String TUPLE = FIELDS + "}";
    private static final String DETAILED =
            FIELDS
                    + """
                    , "subject_details": {"key": "f1", "resource": "folder", "tenant": "acme",
                      "attributes": {"size": 9007199254740993}},
                    "relation_details": {"key": "parent", "name": "Parent"},
                    "object_details": {"key": "doc-1", "resource": "document", "tenant": "acme"},
                    "tenant_details": {"key": "acme", "name": "Acme"}}\
                    """;
    private static final String SENT =
            "{\"object\":\"document:doc-1\",\"relation\":\"parent\",\"subject\":\"folder:f1\"}";

    private static RelationshipTupleCreate.Builder tuple() {
        return RelationshipTupleCreate.builder("folder:f1", "parent", "document:doc-1");
    }

    private static RelationshipTupleDelete toDelete() {
        return RelationshipTupleDelete.builder("folder:f1", "parent", "document:doc-1").build();
    }

    @Test
    void lists() {
        server.then(reply(200, "[" + TUPLE + "]"));
        RelationshipTupleListOptions options =
                RelationshipTupleListOptions.builder()
                        .tenant("a b")
                        .subject("folder:f1")
                        .relation("parent")
                        .objectKey("document:doc-1")
                        .subjectType("folder")
                        .objectType("document")
                        .page(ListOptions.builder().page(2).perPage(5).build())
                        .build();
        Page<RelationshipTupleRead> page = permit.relationshipTuples().list(options);
        assertEquals("folder:f1", page.items().get(0).subject());
        assertSent(
                "GET "
                        + TUPLES
                        + "?tenant=a%20b&subject=folder%3Af1&relation=parent"
                        + "&object=document%3Adoc-1&subject_type=folder&object_type=document"
                        + "&page=2&per_page=5",
                "");
    }

    @Test
    void refusesABlankFilter() {
        RelationshipTupleListOptions.Builder options = RelationshipTupleListOptions.builder();
        assertThrows(IllegalArgumentException.class, () -> options.tenant(""));
        assertThrows(IllegalArgumentException.class, () -> options.subject(""));
        assertThrows(IllegalArgumentException.class, () -> options.relation(""));
        assertThrows(IllegalArgumentException.class, () -> options.objectKey(""));
        assertThrows(IllegalArgumentException.class, () -> options.subjectType(""));
        assertThrows(IllegalArgumentException.class, () -> options.objectType(" "));
    }

    @Test
    void readsAll() {
        server.then(reply(200, "[" + TUPLE + "]"), reply(200, "[]"));
        RelationshipTupleListOptions options =
                RelationshipTupleListOptions.builder().relation("parent").build();
        List<String> objects =
                permit.relationshipTuples().all(options).stream()
                        .map(RelationshipTupleRead::objectKey)
                        .toList();
        assertEquals(List.of("document:doc-1"), objects);
        assertRequest(0, "GET " + TUPLES + "?relation=parent&page=1&per_page=100", "");
        assertRequest(1, "GET " + TUPLES + "?relation=parent&page=2&per_page=100", "");
    }

    @Test
    void listsDetailed() {
        server.then(reply(200, "{\"data\": [" + DETAILED + "], \"total_count\": 1}"));
        RelationshipTupleListOptions options =
                RelationshipTupleListOptions.builder().tenant("acme").build();
        RelationshipTupleDetailedRead tuple =
                permit.relationshipTuples().listDetailed(options).items().get(0);
        ResourceInstanceSummary subject = tuple.subjectDetails();
        assertNotNull(subject);
        assertEquals("f1", subject.key());
        assertEquals(Map.of("size", 9007199254740993L), subject.attributes());
        RelationSummary relation = tuple.relationDetails();
        assertNotNull(relation);
        assertEquals("Parent", relation.name());
        ResourceInstanceSummary object = tuple.objectDetails();
        assertNotNull(object);
        assertEquals("document", object.resource());
        TenantSummary tenant = tuple.tenantDetails();
        assertNotNull(tenant);
        assertEquals("Acme", tenant.name());
        assertSent("GET " + TUPLES + "/detailed?tenant=acme&page=1", "");
    }

    @Test
    void readsAllDetailed() {
        server.then(reply(200, "{\"data\": [" + DETAILED + "]}"), reply(200, "{\"data\": []}"));
        RelationshipTupleListOptions options = RelationshipTupleListOptions.builder().build();
        assertEquals(1, permit.relationshipTuples().allDetailed(options).stream().count());
        assertRequest(0, "GET " + TUPLES + "/detailed?page=1&per_page=100", "");
        assertRequest(1, "GET " + TUPLES + "/detailed?page=2&per_page=100", "");
    }

    @Test
    void creates() {
        server.then(reply(200, TUPLE));
        RelationshipTupleRead created =
                permit.relationshipTuples().create(tuple().tenant("acme").build());
        assertEquals("document:doc-1", created.objectKey());
        assertEquals("4", created.objectId());
        assertSent(
                "POST " + TUPLES,
                "{\"object\":\"document:doc-1\",\"relation\":\"parent\","
                        + "\"subject\":\"folder:f1\",\"tenant\":\"acme\"}");
    }

    @Test
    void createsAgainAfterAnUnclearFailure() {
        assertSentAgain(TUPLE, () -> permit.relationshipTuples().create(tuple().build()));
    }

    @Test
    void deletes() {
        server.then(reply(204, ""));
        permit.relationshipTuples().delete(toDelete());
        assertSent("DELETE " + TUPLES, SENT);
    }

    @Test
    void createsInBulk() {
        server.then(reply(200, "{}"));
        permit.relationshipTuples().bulkCreate(List.of(tuple().build()));
        assertSent("POST " + TUPLES + "/bulk", "{\"operations\":[" + SENT + "]}");
    }

    @Test
    void createsInBulkAgainAfterAnUnclearFailure() {
        assertSentAgain(
                "{}", () -> permit.relationshipTuples().bulkCreate(List.of(tuple().build())));
    }

    @Test
    void deletesInBulk() {
        server.then(reply(200, "{}"));
        permit.relationshipTuples().bulkDelete(List.of(toDelete()));
        assertSent("DELETE " + TUPLES + "/bulk", "{\"idents\":[" + SENT + "]}");
    }

    @Test
    void waitsThroughThePdp() {
        server.then(reply(200, TUPLE), reply(200, TUPLE), reply(204, ""));
        try (Permit client =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .pdpUrl(server.url())
                        .factsViaPdp(true)
                        .build()) {
            RelationshipTuplesService tuples = client.relationshipTuples();
            RelationshipTuplesService waiting = tuples.waitForSync(Duration.ofSeconds(5));
            waiting.create(tuple().build());
            tuples.waitForSync(Duration.ofSeconds(2), SyncPolicy.FAIL).create(tuple().build());
            tuples.delete(toDelete());
            assertThrows(IllegalStateException.class, () -> waiting.delete(toDelete()));
            assertThrows(
                    IllegalStateException.class,
                    () -> waiting.bulkCreate(List.of(tuple().build())));
        }
        List<StubServer.Request> requests = server.requests();
        assertEquals(3, requests.size());
        assertRequest(0, "POST /facts/relationship_tuples", SENT);
        assertEquals("5", requests.get(0).headers().get("X-Wait-Timeout"));
        assertRequest(1, "POST /facts/relationship_tuples", SENT);
        assertEquals("2", requests.get(1).headers().get("X-Wait-Timeout"));
        assertEquals("fail", requests.get(1).headers().get("X-Timeout-Policy"));
        assertRequest(2, "DELETE /facts/relationship_tuples", SENT);
        assertNull(requests.get(2).headers().get("X-Wait-Timeout"));
    }
}
