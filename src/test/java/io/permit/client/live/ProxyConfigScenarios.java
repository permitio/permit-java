package io.permit.client.live;

import static io.permit.client.live.LiveEnvironment.LIVE;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.ListOptions;
import io.permit.client.model.AuthMechanism;
import io.permit.client.model.ProxyConfigCreate;
import io.permit.client.model.ProxyConfigRead;
import io.permit.client.model.ProxyConfigSecret;
import io.permit.client.model.ProxyConfigUpdate;

import org.junit.jupiter.api.Test;

import java.util.Map;

class ProxyConfigScenarios {
    @Test
    void proxyConfigs() {
        var configs = LIVE.permit.proxyConfigs();
        ProxyConfigRead created =
                configs.create(
                        ProxyConfigCreate.builder("proxy-crm", "CRM")
                                .secret(
                                        ProxyConfigSecret.headers(
                                                Map.of("X-Api-Key", "first-value")))
                                .build());
        assertEquals(LIVE.id, created.environmentId());
        ProxyConfigRead got = configs.get("proxy-crm");
        assertEquals(created.id(), got.id());
        assertEquals(AuthMechanism.HEADERS, got.authMechanism());
        assertEquals("first-value", got.secret().revealHeaders().get("X-Api-Key"));
        assertEquals(1, configs.list(ListOptions.builder().perPage(1).build()).items().size());
        assertTrue(
                configs.all(ListOptions.builder().build()).stream()
                        .anyMatch(config -> config.id().equals(created.id())));

        ProxyConfigRead updated =
                configs.update(
                        "proxy-crm",
                        ProxyConfigUpdate.builder()
                                .name("Sales")
                                .secret(ProxyConfigSecret.basic("crm", "second-value"))
                                .build());
        assertEquals("Sales", updated.name());
        assertEquals(AuthMechanism.BASIC, updated.authMechanism());
        assertEquals("crm:second-value", updated.secret().revealText());

        configs.delete("proxy-crm");
        LIVE.awaitGone("proxy-crm", () -> configs.get(created.id()));
    }
}
