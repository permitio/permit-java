package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.StubServer;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserRead;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The service and the test of docs/adding-operations.md. */
@Timeout(60)
class ServiceGuideTest {
    private static final String USER =
            """
            {"key": "alice", "id": "1", "organization_id": "o", "project_id": "p",
             "environment_id": "e", "created_at": "2026-01-01T00:00:00Z",
             "updated_at": "2026-01-01T00:00:00Z"}
            """;

    private static final Path SOURCE =
            Path.of("src/test/java/io/permit/client/ServiceGuideTest.java");
    private static final Pattern EXAMPLE = Pattern.compile("```java\\n(.*?)```", Pattern.DOTALL);

    /** The accessors and the waits, which change Permit and a service that sends facts. */
    private static final Pattern NOT_HERE =
            Pattern.compile("public UsersService (users|waitForSync)\\(.*", Pattern.DOTALL);

    private StubServer server;
    private Permit permit;
    private UsersService users;

    static final class UsersService {
        private static final Route LIST =
                new Route("list_users", "GET", "/v2/facts/{proj_id}/{env_id}/users");
        private static final Route GET =
                new Route("get_user", "GET", "/v2/facts/{proj_id}/{env_id}/users/{user_id}");
        private static final Route CREATE =
                new Route("create_user", "POST", "/v2/facts/{proj_id}/{env_id}/users");

        private final Caller api;

        UsersService(Caller api) {
            this.api = api;
        }

        public Page<UserRead> list(ListOptions options) {
            return api.list(Call.inScope(LIST), options, ModelAccess.codecs().decodeUserRead());
        }

        public Page<UserRead> list() {
            return list(ListOptions.DEFAULT);
        }

        public Paged<UserRead> all(ListOptions options) {
            return api.all(
                    Call.inScope(LIST),
                    Caller.MAX_PER_PAGE,
                    options,
                    ModelAccess.codecs().decodeUserRead());
        }

        public Paged<UserRead> all() {
            return all(ListOptions.DEFAULT);
        }

        public UserRead get(String user) {
            return api.call(Call.inScope(GET, user), ModelAccess.codecs().decodeUserRead());
        }

        public UserRead create(UserCreate user) {
            String body = JsonOutput.write(user, ModelAccess.codecs().encodeUserCreate());
            return api.call(
                    Call.inScope(CREATE).withBody(body), ModelAccess.codecs().decodeUserRead());
        }
    }

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, "[]"));
        permit =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .apiUrl(server.url())
                        .scope("p", "e")
                        .build();
        users = new UsersService(permit.api());
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    private static String withoutSpaces(String text) {
        return text.replaceAll("\\s", "");
    }

    @Test
    void theGuideShowsTheCodeOfThisTest() throws IOException {
        String source = withoutSpaces(Files.readString(SOURCE));
        Matcher example = EXAMPLE.matcher(Files.readString(Path.of("docs/adding-operations.md")));
        int checked = 0;
        while (example.find()) {
            String code = example.group(1);
            if (NOT_HERE.matcher(code).matches()) continue;
            // A nested class has to be static, and the service of the guide is public.
            String here = code.replace("public final class", "static final class");
            assertTrue(source.contains(withoutSpaces(here)), code);
            checked++;
        }
        assertEquals(2, checked, "the service and the test");
    }

    @Test
    void getsAUser() {
        server.then(reply(200, USER));
        UserRead user = users.get("a b");
        assertEquals("alice", user.key());
        assertEquals("GET /v2/facts/p/e/users/a%20b HTTP/1.1", server.requests().get(0).line());
    }

    @Test
    void createsAUser() {
        server.then(reply(201, USER));
        assertEquals("alice", users.create(UserCreate.builder("alice").build()).key());
        StubServer.Request request = server.requests().get(0);
        assertEquals("POST /v2/facts/p/e/users HTTP/1.1", request.line());
        assertEquals("{\"key\":\"alice\"}", request.body());
    }

    @Test
    void listsUsers() {
        String page = "{\"data\": [" + USER + "], \"total_count\": 1, \"page_count\": 1}";
        server.then(reply(200, page), reply(200, "[" + USER + "]"), reply(200, "[" + USER + "]"));
        assertEquals(1, users.list(ListOptions.builder().perPage(1).build()).totalCount());
        assertEquals(1, users.all().stream().count());
        assertEquals(
                "GET /v2/facts/p/e/users?page=1&per_page=1 HTTP/1.1",
                server.requests().get(0).line());
    }
}
