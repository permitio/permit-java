package io.permit.sdk;

import static org.junit.jupiter.api.Assertions.*;

import io.permit.sdk.api.ApiClient;
import io.permit.sdk.enforcement.GetUserPermissionsQuery;
import io.permit.sdk.enforcement.Resource;
import io.permit.sdk.enforcement.User;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PermitConfigTest {
    @Test
    @SuppressWarnings("deprecation") // Covers the OPA address, which 3.0 removes.
    void anAddressThatIsNotUsedMayBeNull() {
        PermitConfig config =
                new PermitConfig.Builder("sample-only")
                        .withPdpAddress(null)
                        .withOpaAddress(null)
                        .withApiUrl(null)
                        .build();
        assertNull(config.getPdpAddress());
        assertNull(config.getOpaAddress());
        assertNull(config.getApiUrl());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(
            strings = {
                "",
                " ",
                "/",
                "localhost:7766",
                "user:sample-password@localhost",
                "ftp://localhost",
                "http:",
                "http://",
                "https:///",
                "http://localhost:port",
                "http://localhost:7766 ",
                "http://localhost:7766#pdp",
                "http://localhost:7766/#"
            })
    @SuppressWarnings("deprecation") // Covers the OPA address, which 3.0 removes.
    void anUnusableAddressIsNamedWhenItIsUsed(String address) throws Exception {
        try (WireServer server = new WireServer()) {
            User user = User.fromString("alice");
            Permit pdp = new Permit(server.config().withPdpAddress(address).build());
            assertRefused("PDP address", () -> pdp.check(user, "read", document()));
            assertRefused("PDP address", () -> pdp.getUserTenants(user));
            Permit opa = new Permit(server.config().withOpaAddress(address).build());
            GetUserPermissionsQuery query = new GetUserPermissionsQuery(user);
            assertRefused("OPA address", () -> opa.getUserPermissionsFromOPA(query));
            ApiClient api = new Permit(server.config().withApiUrl(address).build()).api;
            assertRefused("API URL", () -> api.users.get("alice"));
            assertRefused("API URL", () -> api.users.list());
            PermitConfig.Builder proxied = server.config().withProxyFactsViaPdp(true);
            ApiClient facts = new Permit(proxied.withPdpAddress(address).build()).api;
            assertRefused("PDP address", () -> facts.users.get("alice"));
            assertTrue(server.requests.isEmpty());
        }
    }

    private static Resource document() {
        return Resource.fromString("document:plan");
    }

    private static void assertRefused(String name, Executable call) {
        String message = assertThrows(IllegalArgumentException.class, call).getMessage();
        String expected = " must be an http or https URL with a host and no fragment";
        assertEquals("The " + name + expected, message);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/", "//", "/base", "/base//"})
    void trailingSlashesAreIgnored(String suffix) throws Exception {
        try (WireServer server = new WireServer()) {
            server.response = "{\"allow\":true}";
            Permit permit =
                    new Permit(server.config().withPdpAddress(server.url() + suffix).build());
            assertTrue(permit.check(User.fromString("alice"), "read", document()));
            String base = suffix.contains("base") ? "/base" : "";
            assertEquals(base + "/allowed", server.only().target());
        }
    }
}
