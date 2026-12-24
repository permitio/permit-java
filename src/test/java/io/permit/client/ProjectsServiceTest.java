package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.permit.client.internal.StubServer;
import io.permit.client.model.EnvironmentCreate;
import io.permit.client.model.ProjectCreate;
import io.permit.client.model.ProjectRead;
import io.permit.client.model.ProjectUpdate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** No client here has a scope, so a call that looked one up would send another request. */
@Timeout(60)
class ProjectsServiceTest {
    private static final String PROJECT =
            """
            {"key": "shop", "id": "p1", "organization_id": "o", "name": "Shop",
             "settings": {"region": "eu", "limits": {"users": 5}},
             "created_at": "2026-01-01T00:00:00Z", "updated_at": "2026-01-01T00:00:00Z"}
            """;

    private StubServer server;
    private Permit permit;
    private ProjectsService projects;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(204, ""));
        permit = Permit.builder().apiKey("canary-canary-canary").apiUrl(server.url()).build();
        projects = permit.projects();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    @Test
    void listsProjects() {
        server.then(reply(200, "[" + PROJECT + "]"));
        Page<ProjectRead> page = projects.list(ListOptions.builder().page(2).perPage(5).build());
        assertEquals("shop", page.items().get(0).key());
        assertSent("GET /v2/projects?page=2&per_page=5", "");
    }

    @Test
    void readsAllProjects() {
        server.then(reply(200, "[" + PROJECT + "]"), reply(200, "[]"));
        List<ProjectRead> all = projects.all(ListOptions.builder().build()).stream().toList();
        assertEquals("p1", all.get(0).id());
        assertEquals(
                "GET /v2/projects?page=1&per_page=100 HTTP/1.1", server.requests().get(0).line());
    }

    @Test
    void getsAProjectWithItsSettings() {
        server.then(reply(200, PROJECT));
        ProjectRead project = projects.get("my shop");
        assertEquals("Shop", project.name());
        assertEquals(Map.of("region", "eu", "limits", Map.of("users", 5L)), project.settings());
        assertSent("GET /v2/projects/my%20shop", "");
    }

    @Test
    void createsAProject() {
        server.then(reply(200, PROJECT));
        ProjectCreate project =
                ProjectCreate.builder("shop", "Shop")
                        .initialEnvironments(
                                List.of(EnvironmentCreate.builder("dev", "Dev").build()))
                        .settings(Map.of("region", "eu"))
                        .build();
        assertEquals("p1", projects.create(project).id());
        assertSent(
                "POST /v2/projects",
                "{\"initial_environments\":[{\"key\":\"dev\",\"name\":\"Dev\"}],"
                        + "\"key\":\"shop\",\"name\":\"Shop\",\"settings\":{\"region\":\"eu\"}}");
    }

    @Test
    void updatesAProject() {
        server.then(reply(200, PROJECT));
        ProjectUpdate changes = ProjectUpdate.builder().name("Shop").clearDescription().build();
        assertEquals("Shop", projects.update("my shop", changes).name());
        assertSent("PATCH /v2/projects/my%20shop", "{\"description\":null,\"name\":\"Shop\"}");
    }

    @Test
    void deletesAProject() {
        projects.delete("my shop");
        assertSent("DELETE /v2/projects/my%20shop", "");
    }

    private void assertSent(String methodAndPath, String body) {
        assertEquals(1, server.requests().size());
        StubServer.Request request = server.requests().get(0);
        assertEquals(methodAndPath + " HTTP/1.1", request.line());
        assertEquals(body, request.body());
    }
}
