package io.permit.client.live;

import static io.permit.client.live.LiveEnvironment.LIVE;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.permit.client.ConflictException;
import io.permit.client.ListOptions;
import io.permit.client.NotFoundException;
import io.permit.client.TenantListOptions;
import io.permit.client.TenantUserListOptions;
import io.permit.client.model.TenantCreate;
import io.permit.client.model.TenantRead;
import io.permit.client.model.TenantUpdate;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserRead;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

class TenantScenarios {
    private static final ListOptions ONE_ON_A_PAGE = ListOptions.builder().perPage(1).build();

    @Test
    void tenants() {
        var tenants = LIVE.permit.tenants();
        TenantRead created =
                tenants.create(
                        TenantCreate.builder("ten-acme", "Acme")
                                .description("A live test")
                                .attributes(
                                        Map.of(
                                                "tier", "gold", "seats", 10, "rate", 10.0, "tiny",
                                                1.5e-7, "huge", 1e16))
                                .build());
        assertEquals(LIVE.id, created.environmentId());
        var again = TenantCreate.builder("ten-acme", "Another").build();
        assertThrows(ConflictException.class, () -> tenants.create(again));
        assertEquals("Acme", tenants.get("ten-acme").name());
        assertEquals("gold", tenants.get("ten-acme").attributes().get("tier"));
        assertEquals(created.id(), tenants.get(created.id()).id());
        var search =
                TenantListOptions.builder()
                        .search("ten-acme")
                        .attributeEquals("tier", "gold")
                        .attributeEquals("seats", 10)
                        .attributeEquals("rate", 10.0)
                        .attributeEquals("tiny", 1.5e-7)
                        .attributeEquals("huge", 1e16)
                        .includeTotalCount(true)
                        .build();
        LIVE.await(
                "the tenant in the list",
                () -> tenants.list(search).items().stream().map(TenantRead::id).toList(),
                List.of(created.id())::equals);
        assertEquals(1L, tenants.list(search).totalCount());
        var other = TenantListOptions.builder().attributeEquals("seats", 10.0).build();
        assertEquals(List.of(), tenants.list(other).items());

        var update = TenantUpdate.builder().name("Acme Inc").clearAttributes().build();
        TenantRead updated = tenants.update("ten-acme", update);
        assertEquals("Acme Inc", updated.name());
        assertEquals("A live test", updated.description());
        assertNull(updated.attributes());

        tenants.delete("ten-acme");
        LIVE.awaitGone("ten-acme", () -> tenants.get(created.id()));
    }

    @Test
    void usersOfATenant() {
        LiveData.createTenant("mem-tenant");
        var tenants = LIVE.permit.tenants();
        UserRead ann = tenants.addUser("mem-tenant", UserCreate.builder("mem-ann").build());
        UserRead bob = tenants.addUser("mem-tenant", UserCreate.builder("mem-bob").build());
        var search = TenantUserListOptions.builder().search("mem-ann").build();
        LIVE.await(
                "the user in the tenant",
                () ->
                        tenants.listTenantUsers("mem-tenant", search).items().stream()
                                .map(UserRead::id)
                                .toList(),
                List.of(ann.id())::equals);
        var paged = TenantUserListOptions.builder().page(ONE_ON_A_PAGE).build();
        assertEquals(
                Set.of(ann.id(), bob.id()),
                tenants.allTenantUsers("mem-tenant", paged).stream()
                        .map(UserRead::id)
                        .collect(Collectors.toSet()));

        tenants.removeUser("mem-tenant", "mem-ann");
        assertThrows(NotFoundException.class, () -> tenants.removeUser("mem-tenant", "mem-ann"));
    }

    @Test
    void bulk() {
        var tenants = LIVE.permit.tenants();
        Set<String> both = Set.of("bulk-tenant-1", "bulk-tenant-2");
        tenants.bulkCreate(
                both.stream().map(key -> TenantCreate.builder(key, key).build()).toList());
        var paged = TenantListOptions.builder().search("bulk-tenant").page(ONE_ON_A_PAGE).build();
        LIVE.await(
                "the two tenants",
                () -> tenants.all(paged).stream().map(TenantRead::key).collect(Collectors.toSet()),
                both::equals);
        var newAndKnown =
                List.of(
                        TenantCreate.builder("bulk-tenant-3", "New").build(),
                        TenantCreate.builder("bulk-tenant-1", "Known").build());
        assertThrows(ConflictException.class, () -> tenants.bulkCreate(newAndKnown));
        assertThrows(NotFoundException.class, () -> tenants.get("bulk-tenant-3"));
        tenants.bulkDelete(List.copyOf(both));
        LIVE.await(
                "the end of the two tenants",
                () -> tenants.all(paged).stream().toList(),
                List::isEmpty);
    }
}
