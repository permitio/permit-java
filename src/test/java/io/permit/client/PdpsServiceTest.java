package io.permit.client;

import static io.permit.client.internal.StubServer.drop;
import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import io.permit.client.internal.StubServer;
import io.permit.client.model.PdpConfigRead;
import io.permit.client.model.PdpDataRefreshRequest;
import io.permit.client.model.PdpDataRefreshResponse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

@Timeout(60)
class PdpsServiceTest {
    private static final String SECRET = "opaque-key-of-the-pdp";
    private static final String CONFIG =
            """
            {"id": "c1", "organization_id": "o", "project_id": "p", "environment_id": "e",
             "name": "main", "num_shards": 3, "client_secret": "opaque-key-of-the-pdp",
             "opal_server_access_token": "opaque-key-of-the-pdp"}
            """;
    private static final String REFRESHED = "{\"update_id\": \"u1\", \"pdp_ids\": [\"c1\"]}";

    private StubServer server;
    private Permit permit;
    private PdpsService pdps;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, REFRESHED));
        permit =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .apiUrl(server.url())
                        .scope("p", "e")
                        .retry(RetryPolicy.of(1, Duration.ofMillis(1)))
                        .build();
        pdps = permit.pdps();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    @Test
    void listsConfigsWithoutTheirKeys() {
        server.then(reply(200, "[" + CONFIG + "]"));
        PdpConfigRead config = pdps.list(ListOptions.builder().perPage(5).build()).items().get(0);
        assertEquals("c1", config.id());
        assertEquals("main", config.name());
        assertEquals(3, config.numShards());
        assertFalse(config.toString().contains(SECRET), config.toString());
        assertEquals(
                "GET /v2/pdps/p/e/configs?page=1&per_page=5 HTTP/1.1",
                server.requests().get(0).line());
    }

    @Test
    void offersNoAccessorForTheKey() {
        List<String> accessors =
                Arrays.stream(PdpConfigRead.class.getMethods()).map(Method::getName).toList();
        assertFalse(accessors.contains("clientSecret"), accessors.toString());
        assertFalse(accessors.contains("opalServerAccessToken"), accessors.toString());
    }

    @Test
    void readsAllConfigs() {
        server.then(reply(200, "[" + CONFIG + "]"), reply(200, "[]"));
        assertEquals(1, pdps.all(ListOptions.DEFAULT).stream().count());
        assertEquals(
                "GET /v2/pdps/p/e/configs?page=1&per_page=100 HTTP/1.1",
                server.requests().get(0).line());
    }

    @Test
    void refreshesEnvironment() {
        PdpDataRefreshResponse refreshed =
                pdps.refresh(PdpDataRefreshRequest.builder().reason("import").build());
        assertEquals("u1", refreshed.updateId());
        assertEquals(List.of("c1"), refreshed.pdpIds());
        StubServer.Request request = server.requests().get(0);
        assertEquals("POST /v2/pdps/p/e/configs/refresh HTTP/1.1", request.line());
        assertEquals("{\"reason\":\"import\"}", request.body());
    }

    @Test
    void refreshesPdp() {
        pdps.refreshPdp("a b", PdpDataRefreshRequest.builder().shardId(0).build());
        pdps.refreshPdp("c1", PdpDataRefreshRequest.builder().build());
        StubServer.Request request = server.requests().get(0);
        assertEquals("POST /v2/pdps/p/e/configs/a%20b/refresh HTTP/1.1", request.line());
        assertEquals("{\"shard_id\":0}", request.body());
        assertEquals("{}", server.requests().get(1).body());
    }

    @Test
    void refreshesAgainAfterFailure() {
        server.then(reply(503, "{}"), reply(200, REFRESHED), drop());
        PdpDataRefreshRequest request = PdpDataRefreshRequest.builder().build();
        assertEquals("u1", pdps.refresh(request).updateId());
        assertEquals("u1", pdps.refreshPdp("c1", request).updateId());
        assertEquals(4, server.requests().size());
    }
}
