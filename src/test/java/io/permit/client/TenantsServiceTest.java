package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.permit.client.internal.StubServer;
import io.permit.client.model.TenantCreate;
import io.permit.client.model.TenantRead;
import io.permit.client.model.TenantUpdate;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserRead;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

class TenantsServiceTest extends RoleServiceTestBase {
    private static final String TENANTS = "/v2/facts/p/e/tenants";
    private static final String BULK = "/v2/facts/p/e/bulk/tenants";
    private static final String TENANT =
            "{\"key\": \"acme\", \"name\": \"Acme\", \"last_action_at\": "
                    + "\"2026-01-01T00:00:00Z\", "
                    + COMMON
                    + "}";
    private static final String USER = "{\"key\": \"alice\", " + COMMON + "}";

    @Test
    void lists() {
        server.then(reply(200, "[" + TENANT + "]"));
        TenantListOptions options =
                TenantListOptions.builder()
                        .search("a&b")
                        .page(ListOptions.builder().page(2).perPage(5).build())
                        .build();
        Page<TenantRead> page = permit.tenants().list(options);
        assertEquals("acme", page.items().get(0).key());
        assertSent("GET " + TENANTS + "?search=a%26b&page=2&per_page=5", "");
    }

    @Test
    void listsByAttributesWithTheCount() {
        server.then(reply(200, "{\"data\": [" + TENANT + "], \"total_count\": 7}"));
        TenantListOptions options =
                TenantListOptions.builder()
                        .attributeEquals("tier", "gold")
                        .attributeEquals("seats", 10)
                        .includeTotalCount(true)
                        .build();
        Page<TenantRead> page = permit.tenants().list(options);
        assertEquals("acme", page.items().get(0).key());
        assertEquals(7L, page.totalCount());
        assertSent(
                "GET " + TENANTS + "?attr_tier=gold&attr_seats=10&include_total_count=true&page=1",
                "");
    }

    @Test
    void readsAll() {
        server.then(reply(200, "[" + TENANT + "]"), reply(200, "[]"));
        List<String> keys =
                permit.tenants().all(TenantListOptions.builder().build()).stream()
                        .map(TenantRead::key)
                        .toList();
        assertEquals(List.of("acme"), keys);
        assertRequest(0, "GET " + TENANTS + "?page=1&per_page=100", "");
        assertRequest(1, "GET " + TENANTS + "?page=2&per_page=100", "");
    }

    @Test
    void gets() {
        server.then(reply(200, TENANT));
        assertEquals("Acme", permit.tenants().get("a b").name());
        assertSent("GET " + TENANTS + "/a%20b", "");
    }

    @Test
    void creates() {
        server.then(reply(200, TENANT));
        TenantCreate tenant = TenantCreate.builder("acme", "Acme").build();
        assertEquals("acme", permit.tenants().create(tenant).key());
        assertSent("POST " + TENANTS, "{\"key\":\"acme\",\"name\":\"Acme\"}");
    }

    @Test
    void updates() {
        server.then(reply(200, TENANT));
        TenantUpdate update = TenantUpdate.builder().name("Acme").build();
        assertEquals("acme", permit.tenants().update("a b", update).key());
        assertSent("PATCH " + TENANTS + "/a%20b", "{\"name\":\"Acme\"}");
    }

    @Test
    void deletes() {
        server.then(reply(204, ""));
        permit.tenants().delete("a b");
        assertSent("DELETE " + TENANTS + "/a%20b", "");
    }

    @Test
    void listsTenantUsers() {
        server.then(reply(200, "{\"data\": [" + USER + "], \"total_count\": 1}"));
        TenantUserListOptions options =
                TenantUserListOptions.builder()
                        .search("al")
                        .role("admin")
                        .includeResourceInstanceRoles(true)
                        .build();
        Page<UserRead> page = permit.tenants().listTenantUsers("a b", options);
        assertEquals("alice", page.items().get(0).key());
        assertEquals(1L, page.totalCount());
        assertSent(
                "GET "
                        + TENANTS
                        + "/a%20b/users?search=al&role=admin"
                        + "&include_resource_instance_roles=true&page=1",
                "");
    }

    @Test
    void readsAllTenantUsers() {
        server.then(
                reply(200, "{\"data\": [" + USER + "], \"total_count\": 1}"),
                reply(200, "{\"data\": [], \"total_count\": 1}"));
        TenantUserListOptions options = TenantUserListOptions.builder().build();
        List<String> keys =
                permit.tenants().allTenantUsers("acme", options).stream()
                        .map(UserRead::key)
                        .toList();
        assertEquals(List.of("alice"), keys);
        assertRequest(0, "GET " + TENANTS + "/acme/users?page=1&per_page=100", "");
    }

    @Test
    void addsUser() {
        server.then(reply(200, USER));
        UserRead user = permit.tenants().addUser("a b", UserCreate.builder("alice").build());
        assertEquals("alice", user.key());
        assertSent("POST " + TENANTS + "/a%20b/users", "{\"key\":\"alice\"}");
    }

    @Test
    void removesUser() {
        server.then(reply(204, ""));
        permit.tenants().removeUser("a b", "c d");
        assertSent("DELETE " + TENANTS + "/a%20b/users/c%20d", "");
    }

    @Test
    void createsInBulk() {
        server.then(reply(200, "{}"));
        permit.tenants()
                .bulkCreate(
                        List.of(
                                TenantCreate.builder("acme", "Acme")
                                        .attributes(Map.of("tier", "gold"))
                                        .build()));
        assertSent(
                "POST " + BULK,
                "{\"operations\":[{\"attributes\":{\"tier\":\"gold\"},"
                        + "\"key\":\"acme\",\"name\":\"Acme\"}]}");
    }

    @Test
    void deletesInBulk() {
        server.then(reply(200, "{}"));
        permit.tenants().bulkDelete(List.of("acme", "a b"));
        assertSent("DELETE " + BULK, "{\"idents\":[\"acme\",\"a b\"]}");
    }

    @Test
    void waitsForSyncThroughThePdp() {
        server.then(reply(200, TENANT), reply(200, TENANT));
        try (Permit client =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .pdpUrl(server.url())
                        .factsViaPdp(true)
                        .build()) {
            TenantCreate tenant = TenantCreate.builder("acme", "Acme").build();
            TenantsService tenants = client.tenants();
            TenantsService waiting = tenants.waitForSync(Duration.ofSeconds(5));
            waiting.create(tenant);
            tenants.waitForSync(Duration.ofSeconds(2), SyncPolicy.FAIL).create(tenant);
            assertThrows(IllegalStateException.class, () -> waiting.get("acme"));
        }
        List<StubServer.Request> requests = server.requests();
        assertEquals(2, requests.size());
        assertEquals("POST /facts/tenants HTTP/1.1", requests.get(0).line());
        assertEquals("5", requests.get(0).headers().get("x-wait-timeout"));
        assertEquals("2", requests.get(1).headers().get("x-wait-timeout"));
        assertEquals("fail", requests.get(1).headers().get("x-timeout-policy"));
    }
}
