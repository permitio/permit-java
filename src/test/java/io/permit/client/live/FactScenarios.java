package io.permit.client.live;

import static io.permit.client.live.LiveData.createInstance;
import static io.permit.client.live.LiveData.createResource;
import static io.permit.client.live.LiveEnvironment.LIVE;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.permit.client.ListOptions;
import io.permit.client.RelationshipTupleListOptions;
import io.permit.client.ResourceInstanceListOptions;
import io.permit.client.model.RelationCreate;
import io.permit.client.model.RelationshipTupleCreate;
import io.permit.client.model.RelationshipTupleDelete;
import io.permit.client.model.RelationshipTupleRead;
import io.permit.client.model.ResourceInstanceCreate;
import io.permit.client.model.ResourceInstanceRead;
import io.permit.client.model.ResourceInstanceUpdate;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

class FactScenarios {
    private static final ListOptions ONE_ON_A_PAGE = ListOptions.builder().perPage(1).build();

    @Test
    void resourceInstances() {
        createResource("inst-doc", "read");
        LiveData.createTenant("inst-tenant");
        var instances = LIVE.permit.resourceInstances();
        // A number that a double cannot hold.
        long big = 9_007_199_254_740_993L;
        ResourceInstanceRead created =
                instances.create(
                        ResourceInstanceCreate.builder("budget", "inst-doc", "inst-tenant")
                                .attributes(Map.of("size", big))
                                .build());
        assertEquals("inst-tenant", created.tenant());
        ResourceInstanceRead got = instances.get("inst-doc:budget");
        assertEquals(created.id(), got.id());
        assertEquals(big, ((Number) got.attributes().get("size")).longValue());
        assertEquals(created.id(), instances.get(created.id()).id());

        var update = ResourceInstanceUpdate.builder().attributes(Map.of("draft", true)).build();
        assertEquals(true, instances.update("inst-doc:budget", update).attributes().get("draft"));

        instances.bulkReplace(
                List.of(
                        ResourceInstanceCreate.builder("plan", "inst-doc", "inst-tenant").build(),
                        ResourceInstanceCreate.builder("memo", "inst-doc", "inst-tenant").build()));
        var filter =
                ResourceInstanceListOptions.builder().tenant("inst-tenant").resource("inst-doc");
        Set<String> three = Set.of("budget", "plan", "memo");
        LIVE.await(
                "the list of three instances",
                () -> keys(instances.list(filter.build()).items()),
                three::equals);
        var paged = filter.page(ONE_ON_A_PAGE).build();
        assertEquals(three, keys(instances.all(paged).stream().toList()));
        assertEquals(1, instances.listDetailed(paged).items().size());
        assertEquals(3, instances.allDetailed(paged).stream().count());

        instances.bulkDelete(List.of("inst-doc:plan", "inst-doc:memo"));
        LIVE.awaitGone("plan", () -> instances.get("inst-doc:plan"));
        instances.delete("inst-doc:budget");
        LIVE.awaitGone("budget", () -> instances.get("inst-doc:budget"));
    }

    @Test
    void relationshipTuples() {
        createResource("tuple-folder", "read");
        createResource("tuple-doc", "read");
        LIVE.permit
                .resourceRelations()
                .create(
                        "tuple-doc",
                        RelationCreate.builder("parent", "Parent", "tuple-folder").build());
        LiveData.createTenant("tuple-tenant");
        createInstance("tuple-folder", "finance", "tuple-tenant");
        for (String doc : List.of("one", "two", "three")) {
            createInstance("tuple-doc", doc, "tuple-tenant");
        }
        var tuples = LIVE.permit.relationshipTuples();
        var filter = RelationshipTupleListOptions.builder().subject("tuple-folder:finance");
        assertEquals(List.of(), tuples.list(filter.build()).items());

        RelationshipTupleRead created = tuples.create(tuple("one"));
        assertEquals("tuple-doc:one", created.objectKey());
        assertEquals("tuple-tenant", created.tenant());
        tuples.bulkCreate(List.of(tuple("two"), tuple("three")));
        LIVE.await(
                "the list of three tuples",
                () -> tuples.list(filter.build()).items().size(),
                size -> size == 3);
        var paged = filter.page(ONE_ON_A_PAGE).build();
        assertEquals(3, tuples.all(paged).stream().count());
        assertEquals("parent", tuples.listDetailed(paged).items().get(0).relation());
        assertEquals(3, tuples.allDetailed(paged).stream().count());

        tuples.delete(deleted("one"));
        tuples.bulkDelete(List.of(deleted("two"), deleted("three")));
        LIVE.await(
                "the end of the tuples", () -> tuples.list(filter.build()).items(), List::isEmpty);
    }

    private static RelationshipTupleCreate tuple(String doc) {
        return RelationshipTupleCreate.builder("tuple-folder:finance", "parent", "tuple-doc:" + doc)
                .build();
    }

    private static RelationshipTupleDelete deleted(String doc) {
        return RelationshipTupleDelete.builder("tuple-folder:finance", "parent", "tuple-doc:" + doc)
                .build();
    }

    private static Set<String> keys(List<ResourceInstanceRead> instances) {
        return instances.stream().map(ResourceInstanceRead::key).collect(Collectors.toSet());
    }
}
