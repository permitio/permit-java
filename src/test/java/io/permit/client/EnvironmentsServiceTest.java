package io.permit.client;

import static io.permit.client.internal.StubServer.delayed;
import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import static java.util.Objects.requireNonNull;

import io.permit.client.internal.StubServer;
import io.permit.client.model.EnvironmentCopy;
import io.permit.client.model.EnvironmentCopyConflictStrategy;
import io.permit.client.model.EnvironmentCopyTarget;
import io.permit.client.model.EnvironmentCreate;
import io.permit.client.model.EnvironmentRead;
import io.permit.client.model.EnvironmentUpdate;
import io.permit.client.model.EnvironmentWithStatistics;
import io.permit.client.model.TaskResultEnvironmentRead;
import io.permit.client.model.TaskStatus;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

/** No client here has a scope, so a call that looked one up would send another request. */
@Timeout(60)
class EnvironmentsServiceTest {
    private static final String BASE = "/v2/projects/my%20shop/envs";
    private static final String FIELDS =
            """
            "key": "staging", "id": "e1", "organization_id": "o", "project_id": "p1",
            "name": "Staging", "created_at": "2026-01-01T00:00:00Z",
            "updated_at": "2026-01-01T00:00:00Z"
            """;
    private static final String ENVIRONMENT = "{" + FIELDS + "}";
    private static final String WITH_EMAIL = "{" + FIELDS + ", \"email_configuration\": \"m1\"}";
    private static final EnvironmentCopy COPY =
            EnvironmentCopy.builder(EnvironmentCopyTarget.builder().existing("staging").build())
                    .conflictStrategy(EnvironmentCopyConflictStrategy.OVERWRITE)
                    .build();
    private static final String COPY_JSON =
            "{\"conflict_strategy\":\"overwrite\",\"target_env\":{\"existing\":\"staging\"}}";
    private static final String RESULT = "GET " + BASE + "/my%20dev/copy/async/t%201/result";

    private StubServer server;
    private Permit permit;
    private EnvironmentsService environments;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(204, ""));
        permit = Permit.builder().apiKey("canary-canary-canary").apiUrl(server.url()).build();
        environments = permit.environments();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    @Test
    void listsEnvironments() {
        server.then(reply(200, "[" + WITH_EMAIL + "]"));
        Page<EnvironmentRead> page =
                environments.list("my shop", ListOptions.builder().page(2).perPage(5).build());
        assertEquals("staging", page.items().get(0).key());
        assertSent("GET " + BASE + "?page=2&per_page=5", "");
    }

    @Test
    void readsAllEnvironments() {
        server.then(reply(200, "[" + WITH_EMAIL + "]"), reply(200, "[]"));
        List<EnvironmentRead> all =
                environments.all("my shop", ListOptions.builder().build()).stream().toList();
        assertEquals("e1", all.get(0).id());
        assertEquals(
                "GET " + BASE + "?page=1&per_page=100 HTTP/1.1", server.requests().get(0).line());
    }

    @Test
    void getsAnEnvironment() {
        server.then(reply(200, WITH_EMAIL));
        EnvironmentRead environment = environments.get("my shop", "my dev");
        assertEquals("Staging", environment.name());
        assertEquals("m1", environment.emailConfiguration());
        assertSent("GET " + BASE + "/my%20dev", "");
    }

    @Test
    void createsAnEnvironment() {
        server.then(reply(200, ENVIRONMENT));
        EnvironmentCreate environment = EnvironmentCreate.builder("staging", "Staging").build();
        EnvironmentRead created = environments.create("my shop", environment);
        assertEquals("e1", created.id());
        assertNull(created.emailConfiguration());
        assertSent("POST " + BASE, "{\"key\":\"staging\",\"name\":\"Staging\"}");
    }

    @Test
    void updatesAnEnvironment() {
        server.then(reply(200, ENVIRONMENT));
        EnvironmentUpdate changes =
                EnvironmentUpdate.builder().name("Staging").clearDescription().build();
        assertEquals("Staging", environments.update("my shop", "my dev", changes).name());
        assertSent("PATCH " + BASE + "/my%20dev", "{\"description\":null,\"name\":\"Staging\"}");
    }

    @Test
    void deletesAnEnvironment() {
        environments.delete("my shop", "my dev");
        assertSent("DELETE " + BASE + "/my%20dev", "");
    }

    @Test
    void readsTheStatisticsWithoutTheKeyOfThePdp() {
        String stats =
                "{"
                        + FIELDS
                        + """
                        , "pdp_configs": [{"id": "c1", "organization_id": "o", "project_id": "p1",
                          "environment_id": "e1", "client_secret": "pdp-canary"}],
                        "stats": {"mau": 7, "policies": 1, "resources": 2, "roles": 3,
                          "tenants": 4, "users": 5, "has_decision_logs": true}}
                        """;
        server.then(reply(200, stats));
        EnvironmentWithStatistics read = environments.stats("my shop", "my dev");
        assertEquals(7, read.stats().mau());
        assertEquals("c1", read.pdpConfigs().get(0).id());
        assertFalse(read.toString().contains("pdp-canary"));
        assertSent("GET " + BASE + "/my%20dev/stats", "");
    }

    @Test
    void copiesAnEnvironment() {
        server.then(reply(201, ENVIRONMENT));
        assertEquals("staging", environments.copy("my shop", "my dev", COPY).key());
        assertSent("POST " + BASE + "/my%20dev/copy", COPY_JSON);
    }

    @Test
    void pollsACopyToItsEnd() {
        server.then(
                reply(202, task("processing", "null", "null")),
                reply(200, task("processing", "null", "null")),
                reply(200, task("success", ENVIRONMENT, "null")));
        TaskResultEnvironmentRead task = environments.startCopy("my shop", "my dev", COPY);
        while (task.status().equals(TaskStatus.PROCESSING)) {
            assertNull(task.result());
            task =
                    environments.getCopyResult(
                            "my shop", "my dev", task.taskId(), Duration.ofSeconds(20));
        }
        assertEquals(TaskStatus.SUCCESS, task.status());
        assertEquals("staging", requireNonNull(task.result()).key());
        assertEquals(
                List.of(
                        "POST " + BASE + "/my%20dev/copy/async HTTP/1.1",
                        RESULT + "?wait=20 HTTP/1.1",
                        RESULT + "?wait=20 HTTP/1.1"),
                server.requests().stream().map(StubServer.Request::line).toList());
        assertEquals(COPY_JSON, server.requests().get(0).body());
    }

    @Test
    void startsACopyAndWaitsForItsEnd() {
        server.then(reply(202, task("success", ENVIRONMENT, "null")));
        TaskResultEnvironmentRead task =
                environments.startCopy("my shop", "my dev", COPY, Duration.ofMillis(2500));
        assertEquals(TaskStatus.SUCCESS, task.status());
        assertEquals("staging", requireNonNull(task.result()).key());
        assertSent("POST " + BASE + "/my%20dev/copy/async?wait=2.5", COPY_JSON);
    }

    @Test
    void readsWhyACopyFailed() {
        String error =
                "{\"id\": \"x\", \"title\": \"Conflict\", \"error_code\": \"DUPLICATE_ENTITY\","
                        + " \"message\": \"The role exists\"}";
        server.then(reply(200, task("failure", "null", error)));
        TaskResultEnvironmentRead task = environments.getCopyResult("my shop", "my dev", "t 1");
        assertEquals(TaskStatus.FAILURE, task.status());
        assertNull(task.result());
        assertEquals("The role exists", requireNonNull(task.error()).message());
        assertSent(RESULT, "");
    }

    @Test
    void addsTheWaitForACopyToTheTimeout() {
        server.then(delayed(1500, reply(200, task("success", ENVIRONMENT, "null"))));
        try (Permit impatient = permit.withTimeout(Duration.ofSeconds(1))) {
            TaskResultEnvironmentRead task =
                    impatient
                            .environments()
                            .getCopyResult("my shop", "my dev", "t 1", Duration.ofSeconds(20));
            assertEquals(TaskStatus.SUCCESS, task.status());
        }
        assertEquals(1, server.requests().size());
    }

    @Test
    void addsTheWaitOfANewCopyToTheTimeout() {
        server.then(delayed(1500, reply(202, task("success", ENVIRONMENT, "null"))));
        try (Permit impatient = permit.withTimeout(Duration.ofSeconds(1))) {
            TaskResultEnvironmentRead task =
                    impatient
                            .environments()
                            .startCopy("my shop", "my dev", COPY, Duration.ofSeconds(20));
            assertEquals(TaskStatus.SUCCESS, task.status());
        }
        assertEquals(1, server.requests().size());
    }

    @ParameterizedTest
    @CsvSource({"PT0S,0", "PT0.25S,0.25", "PT1M,60"})
    void sendsTheWaitInSeconds(Duration wait, String seconds) {
        server.then(reply(200, task("processing", "null", "null")));
        environments.getCopyResult("my shop", "my dev", "t 1", wait);
        assertSent(RESULT + "?wait=" + seconds, "");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PT-1S", "PT1M0.001S"})
    void refusesAWaitThatTheApiDoesNotOffer(Duration wait) {
        assertThrows(
                IllegalArgumentException.class,
                () -> environments.getCopyResult("my shop", "my dev", "t 1", wait));
        assertThrows(
                IllegalArgumentException.class,
                () -> environments.startCopy("my shop", "my dev", COPY, wait));
        assertEquals(0, server.requests().size());
    }

    private static String task(String status, String result, String error) {
        return "{\"task_id\": \"t 1\", \"status\": \""
                + status
                + "\", \"result\": "
                + result
                + ", \"error\": "
                + error
                + "}";
    }

    private void assertSent(String methodAndPath, String body) {
        assertEquals(1, server.requests().size());
        StubServer.Request request = server.requests().get(0);
        assertEquals(methodAndPath + " HTTP/1.1", request.line());
        assertEquals(body, request.body());
    }
}
