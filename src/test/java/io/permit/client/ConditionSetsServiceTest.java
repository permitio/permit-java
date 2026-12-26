package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.model.ConditionSetCreate;
import io.permit.client.model.ConditionSetRead;
import io.permit.client.model.ConditionSetType;
import io.permit.client.model.ConditionSetUpdate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

class ConditionSetsServiceTest extends RoleServiceTestBase {
    private static final String SET =
            "{\"key\": \"adults\", \"name\": \"Adults\", \"type\": \"userset\", " + COMMON + "}";
    private static final String SETS = "/v2/schema/p/e/condition_sets";

    @Test
    void listsAPageOfConditionSets() {
        server.then(reply(200, "{\"data\": [" + SET + "], \"total_count\": 7, \"page_count\": 4}"));
        ConditionSetListOptions options =
                ConditionSetListOptions.builder()
                        .search("a&b")
                        .type(ConditionSetType.USERSET)
                        .includeTotalCount(true)
                        .page(ListOptions.builder().page(2).perPage(2).build())
                        .build();
        Page<ConditionSetRead> page = permit.conditionSets().list(options);
        assertEquals("adults", page.items().get(0).key());
        assertEquals(7, page.totalCount());
        assertSent(
                "GET "
                        + SETS
                        + "?search=a%26b&type=userset&include_total_count=true&page=2&per_page=2",
                "");
    }

    @Test
    void readsAllConditionSets() {
        server.then(reply(200, "[" + SET + "]"));
        ConditionSetListOptions options =
                ConditionSetListOptions.builder().type(ConditionSetType.RESOURCESET).build();
        assertEquals(1, permit.conditionSets().all(options).stream().count());
        assertRequest(0, "GET " + SETS + "?type=resourceset&page=1&per_page=100", "");
        assertRequest(1, "GET " + SETS + "?type=resourceset&page=2&per_page=100", "");
    }

    @Test
    void getsAConditionSet() {
        server.then(reply(200, SET));
        assertEquals(ConditionSetType.USERSET, permit.conditionSets().get("a b").type());
        assertSent("GET " + SETS + "/a%20b", "");
    }

    @Test
    void createsAConditionSetAndKeepsLargeNumbers() {
        server.then(reply(200, SET));
        ConditionSetCreate set =
                ConditionSetCreate.builder("adults", "Adults")
                        .conditions(Map.of("user.age", Map.of("greater-than", 9007199254740993L)))
                        .build();
        assertEquals("adults", permit.conditionSets().create(set).key());
        assertSent(
                "POST " + SETS,
                "{\"conditions\":{\"user.age\":{\"greater-than\":9007199254740993}},"
                        + "\"key\":\"adults\",\"name\":\"Adults\"}");
    }

    private static ConditionSetCreate.Builder forDocuments() {
        return ConditionSetCreate.builder("open", "Open").resourceId("document");
    }

    @Test
    void refusesAUserSetWithAResource() {
        for (ConditionSetCreate set :
                List.of(
                        forDocuments().build(),
                        forDocuments().type(ConditionSetType.USERSET).build())) {
            String message =
                    assertThrows(
                                    IllegalArgumentException.class,
                                    () -> permit.conditionSets().create(set))
                            .getMessage();
            assertTrue(message.contains("RESOURCESET"), message);
        }
        assertEquals(List.of(), server.requests());
    }

    @ParameterizedTest
    @ValueSource(strings = {"resourceset", "a_new_type"})
    void createsAnotherSetWithAResource(String type) {
        server.then(reply(200, SET));
        permit.conditionSets().create(forDocuments().type(ConditionSetType.of(type)).build());
        assertSent(
                "POST " + SETS,
                "{\"key\":\"open\",\"name\":\"Open\",\"resource_id\":\"document\",\"type\":\""
                        + type
                        + "\"}");
    }

    @Test
    void updatesAConditionSet() {
        server.then(reply(200, SET));
        ConditionSetUpdate update = ConditionSetUpdate.builder().name("Adults").build();
        assertEquals("Adults", permit.conditionSets().update("a b", update).name());
        assertSent("PATCH " + SETS + "/a%20b", "{\"name\":\"Adults\"}");
    }

    @Test
    void deletesAConditionSet() {
        server.then(reply(204, ""));
        permit.conditionSets().delete("a b");
        assertSent("DELETE " + SETS + "/a%20b", "");
    }

    @Test
    void readsTheAncestorsOfAConditionSetWithOneRequest() {
        server.then(reply(200, "[" + SET + "]"));
        List<ConditionSetRead> ancestors = permit.conditionSets().ancestors("a b");
        assertEquals("adults", ancestors.get(0).key());
        assertSent("GET " + SETS + "/a%20b/ancestors", "");
    }

    @Test
    void readsTheDescendantsOfAConditionSetWithOneRequest() {
        server.then(reply(200, "[" + SET + "]"));
        List<ConditionSetRead> descendants = permit.conditionSets().descendants("a b");
        assertEquals("adults", descendants.get(0).key());
        assertSent("GET " + SETS + "/a%20b/descendants", "");
    }
}
