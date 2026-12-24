package io.permit.sdk.enforcement;

import static org.junit.jupiter.api.Assertions.*;

import io.permit.sdk.Permit;
import io.permit.sdk.WireServer;
import io.permit.sdk.util.Context;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.List;
import java.util.Set;

class DecisionsTest {
    private static final User USER = User.fromString("alice");
    private static final Resource DOCUMENT = Resource.fromString("document:plan");
    private WireServer server;
    private Permit permit;

    @BeforeEach
    void start() throws IOException {
        server = new WireServer();
        permit = new Permit(server.config().build());
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private boolean[] bulk() throws Exception {
        return permit.bulkCheck(List.of(new CheckQuery(USER, "read", DOCUMENT)));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void booleanDecisionsAreReturned(boolean allow) throws Exception {
        server.response = "{\"allow\":" + allow + ",\"debug\":{\"allow\":[1,null,\"x\"]}}";
        assertEquals(allow, permit.check(USER, "read", DOCUMENT));
        assertEquals(allow, permit.checkUrl(USER, "GET", "https://example.com", "default"));
        server.response = "{\"allow\":[" + server.response + "]}";
        assertArrayEquals(new boolean[] {allow}, bulk());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"allow\":null}",
                "{\"allow\":\"true\"}",
                "{\"allow\":\"yes\"}",
                "{\"allow\":\"\"}",
                "{\"allow\":1}",
                "{\"allow\":[true]}",
                "{\"allow\":{\"allow\":true}}",
                "{\"allow\":TRUE}",
                "{\"allow\":truE}",
                "{allow:true}",
                "{\"allow\":false,\"allow\":true}",
                "true"
            })
    void anythingElseIsAnError(String decision) {
        server.response = decision;
        assertThrows(IOException.class, () -> permit.check(USER, "read", DOCUMENT));
        assertThrows(
                IOException.class,
                () -> permit.checkUrl(USER, "GET", "https://example.com", "default"));
        server.response = "{\"allow\":[" + decision + "]}";
        assertThrows(IOException.class, this::bulk);
        String tenant = "\"tenant\":{\"key\":\"acme\"}";
        String entry =
                decision.equals("{}")
                        ? "{" + tenant + "}"
                        : decision.replaceFirst("}$", "," + tenant + "}");
        server.response = "{\"allowed_tenants\":[" + entry + "]}";
        assertThrows(
                IOException.class, () -> permit.checkInAllTenants(USER, "read", DOCUMENT), entry);
    }

    @Test
    void upperCaseLettersOutsideLiteralsAreAccepted() throws Exception {
        server.response =
                "{\"Score\":1.5E3,\"text\":\"a \\\" TRUE \\\\\",\"allow\":true,\"n\":-2E-1}";
        assertTrue(permit.check(USER, "read", DOCUMENT));
    }

    @Test
    void onlyAllowedTenantsAreReturned() throws Exception {
        server.response =
                "{\"allowed_tenants\":["
                        + "{\"allow\":true,\"tenant\":{\"key\":\"a\",\"attributes\":{\"tier\":1}}},"
                        + "{\"allow\":false,\"tenant\":{\"key\":\"b\",\"attributes\":{}}},"
                        + "{\"allow\":true,\"tenant\":{\"key\":\"c\",\"attributes\":{}}}]}";
        List<TenantDetails> tenants = permit.checkInAllTenants(USER, "read", DOCUMENT);
        assertEquals(List.of("a", "c"), tenants.stream().map(tenant -> tenant.key).toList());
        assertEquals(1.0, tenants.get(0).attributes.get("tier"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"allowed_tenants\":null}",
                "{\"allowed_tenants\":[null]}",
                "{\"allowed_tenants\":[{\"allow\":true}]}",
                "{\"allowed_tenants\":[{\"allow\":true,\"tenant\":{}}]}"
            })
    void incompleteTenantRepliesAreErrors(String reply) {
        server.response = reply;
        assertThrows(IOException.class, () -> permit.checkInAllTenants(USER, "read", DOCUMENT));
    }

    @Test
    void userTenantsAreReturned() throws Exception {
        server.response =
                "[{\"key\":\"a\",\"attributes\":{\"tier\":1},\"name\":\"A\",\"id\":null},"
                        + "{\"key\":\"b\",\"attributes\":null},{\"key\":\"c\"}]";
        List<TenantDetails> tenants = permit.getUserTenants(USER);
        assertEquals(List.of("a", "b", "c"), tenants.stream().map(tenant -> tenant.key).toList());
        assertEquals(1.0, tenants.get(0).attributes.get("tier"));
        server.response = "[]";
        assertTrue(permit.getUserTenants(USER).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "[null]",
                "[{}]",
                "[{\"attributes\":{}}]",
                "[{\"key\":null,\"attributes\":{}}]",
                "[{\"key\":\"a\",\"attributes\":{}},null]"
            })
    void userTenantsWithoutAKeyAreErrors(String reply) {
        server.response = reply;
        assertThrows(IOException.class, () -> permit.getUserTenants(USER));
        assertThrows(IOException.class, () -> permit.getUserTenants(USER, new Context()));
    }

    @SuppressWarnings("deprecation") // Covers the call to OPA, which 3.0 removes.
    private UserPermissions opaPermissions() throws Exception {
        return new Permit(server.config().withOpaAddress(server.url()).build())
                .getUserPermissionsFromOPA(new GetUserPermissionsQuery(USER));
    }

    @Test
    void userPermissionsAreReturned() throws Exception {
        String reply =
                "{\"document:plan\":{\"tenant\":null,\"permissions\":[\"document:read\"],\"more\":1},"
                    + "\"__tenant:acme\":{}}";
        server.response = reply;
        UserPermissions direct = permit.getUserPermissions(new GetUserPermissionsQuery(USER));
        server.response = "{\"result\":" + reply + "}";
        for (UserPermissions permissions : List.of(direct, opaPermissions())) {
            assertEquals(Set.of("document:plan", "__tenant:acme"), permissions.keySet());
            assertEquals(List.of("document:read"), permissions.get("document:plan").permissions);
        }
        server.response = "{}";
        assertTrue(permit.getUserPermissions(new GetUserPermissionsQuery(USER)).isEmpty());
        server.response = "{\"result\":{}}";
        assertTrue(opaPermissions().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"document:plan\":null}",
                "{\"document:plan\":{\"permissions\":[]},\"document:other\":null}"
            })
    void nullUserPermissionsAreErrors(String reply) {
        server.response = reply;
        assertThrows(
                IOException.class,
                () -> permit.getUserPermissions(new GetUserPermissionsQuery(USER)));
        server.response = "{\"result\":" + reply + "}";
        assertThrows(IOException.class, this::opaPermissions);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"result\":null}", "{\"decision_id\":\"1\"}"})
    void anOpaReplyWithoutAResultIsAnError(String reply) {
        server.response = reply;
        assertThrows(IOException.class, this::opaPermissions);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                " ",
                ":",
                ":plan",
                " :plan",
                "document:",
                "document: ",
                "document::",
                "document:plan:",
                "document:plan:2"
            })
    void incompleteResourceStringsAreRefused(String resource) {
        assertThrows(IllegalArgumentException.class, () -> Resource.fromString(resource));
        assertThrows(IllegalArgumentException.class, () -> new Resource.Builder(resource));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    void blankResourceKeysAreRefused(String key) {
        Resource.Builder builder = new Resource.Builder("document");
        assertThrows(IllegalArgumentException.class, () -> builder.withKey(key));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"plan", "plan:2"})
    void otherResourceKeysAreSentAsTheyAre(String key) throws Exception {
        server.response = "{\"allow\":true}";
        permit.check(USER, "read", new Resource.Builder("document").withKey(key).build());
        String sent = key == null ? "{\"type\":\"document\"," : "\"key\":\"" + key + "\"";
        assertTrue(server.only().body().contains(sent), server.only().body());
        assertEquals(key != null, server.only().body().contains("\"type\":\"document\",\"key\""));
    }
}
