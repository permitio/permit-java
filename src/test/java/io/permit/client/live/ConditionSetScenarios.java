package io.permit.client.live;

import static io.permit.client.live.LiveEnvironment.LIVE;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.ConditionSetListOptions;
import io.permit.client.ConditionSetRuleListOptions;
import io.permit.client.ListOptions;
import io.permit.client.model.AttributeType;
import io.permit.client.model.ConditionSetCreate;
import io.permit.client.model.ConditionSetRead;
import io.permit.client.model.ConditionSetRuleCreate;
import io.permit.client.model.ConditionSetRuleRemove;
import io.permit.client.model.ConditionSetType;
import io.permit.client.model.ConditionSetUpdate;
import io.permit.client.model.ResourceAttributeCreate;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

class ConditionSetScenarios {
    @Test
    void conditionSets() {
        var sets = LIVE.permit.conditionSets();
        ConditionSetRead parent = createUserSet("set-staff", "@example.com");
        ConditionSetRead child = createUserSet("set-managers", "manager@example.com");
        assertEquals(ConditionSetType.USERSET, parent.type());
        assertEquals(child.id(), sets.get("set-managers").id());

        var search =
                ConditionSetListOptions.builder()
                        .type(ConditionSetType.USERSET)
                        .search("set-staff")
                        .build();
        assertEquals(List.of("set-staff"), keys(sets.list(search).items()));
        var paged =
                ConditionSetListOptions.builder()
                        .page(ListOptions.builder().perPage(1).build())
                        .build();
        List<String> all = keys(sets.all(paged).stream().toList());
        assertTrue(all.containsAll(List.of("set-staff", "set-managers")), all::toString);

        ConditionSetRead updated =
                sets.update(
                        "set-managers",
                        ConditionSetUpdate.builder().name("Bosses").parentId(parent.id()).build());
        assertEquals("Bosses", updated.name());
        assertEquals(child.conditions(), updated.conditions());
        assertEquals(List.of("set-staff"), keys(sets.ancestors("set-managers")));
        assertEquals(List.of("set-managers"), keys(sets.descendants("set-staff")));

        sets.delete("set-managers");
        LIVE.awaitGone("set-managers", () -> sets.get("set-managers"));
    }

    @Test
    void rules() {
        LiveData.createResource("rule-doc", "read");
        // A resource set can only test an attribute that its resource has.
        LIVE.permit
                .resourceAttributes()
                .create(
                        "rule-doc",
                        ResourceAttributeCreate.builder("private", AttributeType.BOOL).build());
        createUserSet("rule-staff", "@example.com");
        String resourceId = LIVE.permit.resources().get("rule-doc").id();
        LIVE.permit
                .conditionSets()
                .create(
                        ConditionSetCreate.builder("rule-public", "Public")
                                .type(ConditionSetType.RESOURCESET)
                                .resourceId(resourceId)
                                .conditions(where("resource.private", Map.of("equals", false)))
                                .build());
        var rules = LIVE.permit.conditionSetRules();
        var created =
                rules.create(
                        ConditionSetRuleCreate.builder("rule-staff", "rule-doc:read", "rule-public")
                                .build());
        assertEquals(1, created.size());
        assertEquals("rule-staff", created.get(0).userSet());

        var filter =
                ConditionSetRuleListOptions.builder()
                        .userSet("rule-staff")
                        .resourceSet("rule-public")
                        .permission("read")
                        .build();
        assertEquals(created.get(0).id(), rules.list(filter).items().get(0).id());
        assertEquals(1, rules.all(filter).stream().count());

        rules.delete(
                ConditionSetRuleRemove.builder("rule-staff", "rule-doc:read", "rule-public")
                        .build());
        LIVE.await("the delete", () -> rules.list(filter).items(), List::isEmpty);
    }

    private static ConditionSetRead createUserSet(String key, String email) {
        return LIVE.permit
                .conditionSets()
                .create(
                        ConditionSetCreate.builder(key, key)
                                .type(ConditionSetType.USERSET)
                                .conditions(where("user.email", Map.of("contains", email)))
                                .build());
    }

    private static Map<String, Object> where(String attribute, Map<String, Object> test) {
        return Map.of("allOf", List.of(Map.of("allOf", List.of(Map.of(attribute, test)))));
    }

    private static List<String> keys(List<ConditionSetRead> sets) {
        return sets.stream().map(ConditionSetRead::key).toList();
    }
}
