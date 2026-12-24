package io.permit.client.live;

import static io.permit.client.live.LiveEnvironment.LIVE;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.ListOptions;
import io.permit.client.ResourceActionGroupListOptions;
import io.permit.client.ResourceActionListOptions;
import io.permit.client.ResourceListOptions;
import io.permit.client.model.ActionBlockEditable;
import io.permit.client.model.AttributeType;
import io.permit.client.model.RelationCreate;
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

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

class ResourceScenarios {
    private static final ListOptions ONE_ON_A_PAGE = ListOptions.builder().perPage(1).build();

    @Test
    void resources() {
        var resources = LIVE.permit.resources();
        String key = "res-invoice";
        ResourceRead created =
                resources.create(
                        ResourceCreate.builder(key, "Invoice", actions("read", "write"))
                                .description("An invoice")
                                .typeAttributes(Map.of("owner", "billing"))
                                .build());
        assertEquals(key, created.key());
        assertEquals(LIVE.id, created.environmentId());
        assertEquals(Set.of("read", "write"), created.actions().keySet());
        create("res-receipt");

        assertEquals(created.id(), resources.get(key).id());
        assertEquals(created.id(), resources.get(created.id()).id());
        var search = ResourceListOptions.builder().search(key);
        assertEquals(
                List.of(key),
                resources.list(search.build()).items().stream().map(ResourceRead::key).toList());
        var owned = ResourceListOptions.builder().attributeEquals("owner", "billing").build();
        assertEquals(List.of(key), resources.all(owned).stream().map(ResourceRead::key).toList());
        var paged = ResourceListOptions.builder().page(ONE_ON_A_PAGE).build();
        List<String> all = resources.all(paged).stream().map(ResourceRead::key).toList();
        assertTrue(all.containsAll(List.of(key, "res-receipt")), all::toString);

        ResourceRead updated = resources.update(key, ResourceUpdate.builder().name("Bill").build());
        assertEquals("Bill", updated.name());
        assertEquals("An invoice", updated.description());
        ResourceRead replaced =
                resources.replace(key, ResourceReplace.builder("Bill", actions("pay")).build());
        assertEquals(created.id(), replaced.id());
        assertEquals(Set.of("pay"), replaced.actions().keySet());

        resources.delete(key);
        LIVE.awaitGone(key, () -> resources.get(key));
    }

    @Test
    void actions() {
        create("act-invoice");
        var actions = LIVE.permit.resourceActions();
        ResourceActionRead created =
                actions.create(
                        "act-invoice",
                        ResourceActionCreate.builder("approve", "Approve")
                                .attributes(Map.of("risk", 0.5))
                                .build());
        assertEquals("approve", created.key());
        assertEquals(created.id(), actions.get("act-invoice", "approve").id());
        var risky = ResourceActionListOptions.builder().attributeEquals("risk", 0.5).build();
        assertEquals(
                List.of("approve"),
                actions.list("act-invoice", risky).items().stream()
                        .map(ResourceActionRead::key)
                        .toList());
        var paged = ResourceActionListOptions.builder().page(ONE_ON_A_PAGE).build();
        assertTrue(
                actions.all("act-invoice", paged).stream()
                        .anyMatch(action -> action.id().equals(created.id())));
        var update = ResourceActionUpdate.builder().description("Allow the payment").build();
        assertEquals(
                "Allow the payment",
                actions.update("act-invoice", "approve", update).description());
        actions.delete("act-invoice", "approve");
        LIVE.awaitGone("approve", () -> actions.get("act-invoice", "approve"));
    }

    @Test
    void actionGroups() {
        create("grp-invoice");
        var groups = LIVE.permit.resourceActionGroups();
        ResourceActionGroupRead created =
                groups.create(
                        "grp-invoice",
                        ResourceActionGroupCreate.builder("viewing", "Viewing")
                                .actions(List.of("read"))
                                .attributes(Map.of("risk", "low"))
                                .build());
        assertEquals(List.of("read"), created.actions());
        assertEquals(created.id(), groups.get("grp-invoice", "viewing").id());
        var low = ResourceActionGroupListOptions.builder().attributeEquals("risk", "low").build();
        assertEquals(
                List.of("viewing"),
                groups.list("grp-invoice", low).items().stream()
                        .map(ResourceActionGroupRead::key)
                        .toList());
        var high = ResourceActionGroupListOptions.builder().attributeEquals("risk", "high").build();
        assertEquals(List.of(), groups.list("grp-invoice", high).items());
        var paged = ResourceActionGroupListOptions.builder().page(ONE_ON_A_PAGE).build();
        assertEquals(
                List.of("viewing"),
                groups.all("grp-invoice", paged).stream()
                        .map(ResourceActionGroupRead::key)
                        .toList());
        var update = ResourceActionGroupUpdate.builder().name("Looking").build();
        assertEquals("Looking", groups.update("grp-invoice", "viewing", update).name());
        groups.delete("grp-invoice", "viewing");
        LIVE.awaitGone("viewing", () -> groups.get("grp-invoice", "viewing"));
    }

    @Test
    void attributes() {
        create("att-invoice");
        var attributes = LIVE.permit.resourceAttributes();
        ResourceAttributeRead created =
                attributes.create(
                        "att-invoice",
                        ResourceAttributeCreate.builder("amount", AttributeType.NUMBER).build());
        assertEquals(AttributeType.NUMBER, created.type());
        assertEquals(created.id(), attributes.get("att-invoice", "amount").id());
        assertTrue(
                attributes.list("att-invoice", ListOptions.builder().build()).items().stream()
                        .anyMatch(attribute -> attribute.id().equals(created.id())));
        assertTrue(
                attributes.all("att-invoice", ONE_ON_A_PAGE).stream()
                        .anyMatch(attribute -> attribute.id().equals(created.id())));
        var update = ResourceAttributeUpdate.builder().description("In euros").build();
        assertEquals("In euros", attributes.update("att-invoice", "amount", update).description());
        attributes.delete("att-invoice", "amount");
        LIVE.awaitGone("amount", () -> attributes.get("att-invoice", "amount"));
    }

    @Test
    void relations() {
        create("rel-folder");
        create("rel-invoice");
        var relations = LIVE.permit.resourceRelations();
        var created =
                relations.create(
                        "rel-invoice",
                        RelationCreate.builder("parent", "Parent", "rel-folder").build());
        assertEquals("rel-folder", created.subjectResource());
        assertEquals(created.id(), relations.get("rel-invoice", "parent").id());
        assertEquals(
                1, relations.list("rel-invoice", ListOptions.builder().build()).items().size());
        assertEquals(1, relations.all("rel-invoice", ONE_ON_A_PAGE).stream().count());
        relations.delete("rel-invoice", "parent");
        LIVE.awaitGone("parent", () -> relations.get("rel-invoice", "parent"));
    }

    private static void create(String key) {
        LIVE.permit.resources().create(ResourceCreate.builder(key, key, actions("read")).build());
    }

    private static Map<String, ActionBlockEditable> actions(String... keys) {
        return LiveData.actions(keys);
    }
}
