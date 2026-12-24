package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ActionBlockEditable;
import io.permit.client.model.AttributeType;
import io.permit.client.model.ConditionSetRuleCreate;
import io.permit.client.model.ConditionSetRuleRead;
import io.permit.client.model.ElementsLogin;
import io.permit.client.model.GroupAddRole;
import io.permit.client.model.GroupAssignUser;
import io.permit.client.model.ProjectCreate;
import io.permit.client.model.RelationshipTupleRead;
import io.permit.client.model.ResourceCreate;
import io.permit.client.model.ResourceInstanceCreate;
import io.permit.client.model.ResourceRead;
import io.permit.client.model.ResourceUpdate;
import io.permit.client.model.RoleAssignmentCreate;
import io.permit.client.model.RoleAssignmentRead;
import io.permit.client.model.RoleAssignmentRemove;
import io.permit.client.model.RoleCreate;
import io.permit.client.model.RoleRead;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserRoleCreate;
import io.permit.client.model.UserUpdate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The 3.0 code of MIGRATION.md, and the behaviour that the guide describes. */
@Timeout(60)
class MigrationGuideTest {
    private static final Path SOURCE =
            Path.of("src/test/java/io/permit/client/MigrationGuideTest.java");
    private static final Pattern EXAMPLE =
            Pattern.compile("(?:(2\\.x|3\\.0):\\n\\n)?```java\\n(.*?)```", Pattern.DOTALL);
    private static final Pattern COMMENT_LINE =
            Pattern.compile("^\\s*(//|/?\\*).*$", Pattern.MULTILINE);

    private static final String COMMON =
            """
            "id": "35e2a6ea1d3942bd8af03cfed98eb156", "organization_id": "o", "project_id": "p",
            "environment_id": "e", "created_at": "2026-12-22T18:33:40+00:00",
            "updated_at": "2026-12-22T18:33:40+00:00"
            """;

    private static final String ROLE =
            """
            {"key": "editor", "name": "Editor", "attributes": {"level": 5, "ratio": 0.5}, %s}
            """
                    .formatted(COMMON);

    private static final String RESOURCE =
            """
            {"key": "document", "name": "Document", "actions": {}, %s}
            """
                    .formatted(COMMON);

    private StubServer server;
    private Permit permit;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, "[]"));
        permit =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .apiUrl(server.url())
                        .pdpUrl(server.url())
                        .scope("p", "e")
                        .build();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    private static String codeOf(String text) {
        return COMMENT_LINE.matcher(text).replaceAll("").replaceAll("\\s", "");
    }

    @Test
    void theGuideShowsOnlyCodeOfThisClass() throws IOException {
        String source = codeOf(Files.readString(SOURCE));
        Matcher example = EXAMPLE.matcher(Files.readString(Path.of("MIGRATION.md")));
        int checked = 0;
        while (example.find()) {
            String version = example.group(1);
            assertTrue(version != null, "An example without a version: " + example.group(2));
            if (version.equals("2.x")) continue;
            assertTrue(source.contains(codeOf(example.group(2))), example.group(2));
            checked++;
        }
        assertTrue(checked > 0, "The guide has no 3.0 example");
    }

    @Test
    void createsAClient() {
        String apiKey = "canary-canary-canary";
        Permit permit =
                Permit.builder()
                        .apiKey(apiKey)
                        .pdpUrl("http://localhost:7766")
                        .timeout(Duration.ofSeconds(10))
                        .build();
        assertTrue(permit.toString().contains("http://localhost:7766"));
        permit.close();
    }

    @Test
    void choosesAScope() {
        Permit staging = permit.withScope("my-project", "staging");
        List<RoleRead> roles = staging.roles().list().items();
        assertTrue(roles.isEmpty());
        assertEquals(
                "GET /v2/schema/my-project/staging/roles?page=1 HTTP/1.1",
                server.requests().get(0).line());
    }

    private static final class Denied extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    private String nameOf(String key) {
        try {
            return permit.roles().get(key).name();
        } catch (NotFoundException e) {
            return "";
        } catch (PermitException e) {
            throw new Denied();
        }
    }

    @Test
    void handlesErrors() {
        server.then(reply(200, ROLE), reply(404, "{}"), reply(403, "{}"));
        assertEquals("Editor", nameOf("editor"));
        assertEquals("", nameOf("editor"));
        assertThrows(Denied.class, () -> nameOf("editor"));
        assertFalse(IOException.class.isAssignableFrom(PermitException.class));
        assertFalse(PermitException.class.isAssignableFrom(IllegalStateException.class));
    }

    @Test
    void readsAllPages() {
        String viewer = ROLE.replace("Editor", "Viewer");
        server.then(reply(200, "[" + ROLE + "]"), reply(200, "[" + viewer + "]"));
        List<String> names = new ArrayList<>();
        for (RoleRead role : permit.roles().all()) {
            names.add(role.name());
        }
        assertEquals(List.of("Editor", "Viewer"), names);
        assertEquals(3, server.requests().size());
        assertTrue(server.requests().get(0).line().contains("per_page=100"));
    }

    @Test
    void readsNumbers() {
        server.then(reply(200, ROLE));
        RoleRead role = permit.roles().get("editor");
        int level = 0;
        Object value = role.attributes().get("level");
        if (value instanceof Number number) {
            level = number.intValue();
        }
        assertEquals(5, level);
        assertEquals(5L, value);
        assertEquals("0.5", role.attributes().get("ratio").toString());
        assertThrows(UnsupportedOperationException.class, () -> role.attributes().put("level", 6));
    }

    @Test
    void sendsNullsAndRefusesOtherTypes() {
        server.then(reply(200, ROLE));
        Map<String, Object> attributes = new java.util.HashMap<>();
        attributes.put("level", null);
        permit.roles()
                .create(RoleCreate.builder("editor", "Editor").attributes(attributes).build());
        assertEquals(
                "{\"attributes\":{\"level\":null},\"key\":\"editor\",\"name\":\"Editor\"}",
                server.requests().get(0).body());
        Map<String, Object> dates = Map.of("since", new Date(0));
        assertThrows(
                IllegalArgumentException.class,
                () -> RoleCreate.builder("editor", "Editor").attributes(dates));
    }

    @Test
    void createsAResource() {
        server.then(reply(200, RESOURCE));
        ResourceRead document =
                permit.resources()
                        .create(
                                ResourceCreate.builder(
                                                "document",
                                                "Document",
                                                Map.of(
                                                        "read",
                                                        ActionBlockEditable.builder().build()))
                                        .description("A document")
                                        .build());
        String id = document.id();
        assertEquals("35e2a6ea1d3942bd8af03cfed98eb156", id);
        assertEquals(
                "{\"actions\":{\"read\":{}},\"description\":\"A document\",\"key\":\"document\","
                        + "\"name\":\"Document\"}",
                server.requests().get(0).body());
    }

    @Test
    void clearsAField() {
        server.then(reply(200, RESOURCE));
        permit.resources().update("document", ResourceUpdate.builder().clearDescription().build());
        assertEquals("{\"description\":null}", server.requests().get(0).body());
        assertThrows(NullPointerException.class, () -> ResourceUpdate.builder().description(null));
    }

    @Test
    void createsARule() {
        List<ConditionSetRuleRead> rules =
                permit.conditionSetRules()
                        .create(
                                ConditionSetRuleCreate.builder("staff", "document:read", "drafts")
                                        .build());
        assertTrue(rules.isEmpty());
    }

    @Test
    void keepsAnUnknownEnumValue() {
        AttributeType type = AttributeType.of("point");
        assertFalse(type.isKnown());
        assertEquals("point", type.value());
        assertTrue(AttributeType.of("bool") == AttributeType.BOOL);
    }

    @Test
    void sendsARefusedCreateAgainAndAFailedOneOnce() {
        server.then(reply(429, "{}", "Retry-After: 0"), reply(200, ROLE));
        RoleCreate role = RoleCreate.builder("editor", "Editor").build();
        assertEquals("editor", permit.roles().create(role).key());
        assertEquals(2, server.requests().size());
        server.then(reply(503, "{}"));
        assertThrows(ServerException.class, () -> permit.roles().create(role));
        assertEquals(3, server.requests().size());
    }

    @Test
    void asksForADecision() {
        server.then(reply(200, "{\"allow\":true}"));
        User user = User.of("john").withFirstName("John").withAttribute("department", "finance");
        Resource budget = Resource.of("document", "budget").inTenant("acme");
        boolean allowed = permit.check(user, "read", budget);
        assertTrue(allowed);
        assertEquals(
                "{\"user\":{\"key\":\"john\",\"first_name\":\"John\","
                        + "\"attributes\":{\"department\":\"finance\"}},\"action\":\"read\","
                        + "\"resource\":{\"type\":\"document\",\"key\":\"budget\","
                        + "\"tenant\":\"acme\",\"context\":{\"tenant\":\"acme\"}}}",
                server.requests().get(0).body());
        assertEquals("john", user.key());
        assertFalse(user.toString().equals("john"));
        assertFalse(budget.toString().equals("document:budget"));
    }

    @Test
    void asksForSeveralDecisions() {
        server.then(reply(200, "{\"allow\":[{\"allow\":true},{\"allow\":false}]}"));
        User user = User.of("john");
        List<Boolean> decisions =
                permit.bulkCheck(
                        List.of(
                                CheckRequest.of(user, "read", Resource.of("document", "budget")),
                                CheckRequest.of(user, "edit", Resource.of("document", "budget"))));
        assertEquals(List.of(true, false), decisions);
    }

    @Test
    void listsPermissions() {
        server.then(reply(200, "{\"__tenant:acme\":{\"permissions\":[\"document:read\"]}}"));
        User user = User.of("john");
        Map<String, ObjectPermissions> permissions =
                permit.getUserPermissions(
                        UserPermissionsQuery.of(user)
                                .withTenants(List.of("acme"))
                                .withResourceTypes(List.of("__tenant")));
        List<String> inAcme = permissions.get("__tenant:acme").permissions();
        assertEquals(List.of("document:read"), inAcme);
    }

    @Test
    void sharesAContextWithEveryDecision() {
        server.then(reply(200, "{\"allow\":true}"), reply(200, "{\"allow\":[{\"allow\":true}]}"));
        String apiKey = "canary-canary-canary";
        String pdpUrl = server.url();
        Map<String, Object> shared = Map.of("request", Map.of("region", "eu", "channel", "web"));
        Permit permit = Permit.builder().apiKey(apiKey).pdpUrl(pdpUrl).context(shared).build();
        User user = User.of("john");
        Resource document = Resource.of("document");
        Map<String, Object> own = Map.of("request", Map.of("channel", "mobile"));
        permit.check(user, "read", document, own);
        permit.bulkCheck(List.of(CheckRequest.of(user, "read", document)));
        permit.close();
        assertEquals(
                Map.of("request", Map.of("region", "eu", "channel", "mobile")),
                Bodies.object(server.requests().get(0).body()).get("context"));
        assertEquals(
                Map.of("request", Map.of("region", "eu", "channel", "web")),
                Bodies.contextOf(server.requests().get(1).body(), 0));
    }

    @Test
    void refusesBlankAndEmptyValues() {
        User user = User.of("john");
        Resource document = Resource.of("document");
        assertRefused(() -> User.of(""));
        assertRefused(() -> Resource.of("document", ""));
        assertRefused(() -> Resource.of("document:budget"));
        assertRefused(() -> document.inTenant(" "));
        assertRefused(() -> permit.check(user, "", document));
        assertRefused(() -> permit.checkUrl(user, "GET", "", "acme"));
        assertRefused(() -> permit.checkUrl(user, "GET", "https://acme.example", ""));
        assertRefused(() -> UserPermissionsQuery.of(user).withTenants(List.of()));
        assertRefused(() -> UserPermissionsQuery.of(user).withResources(List.of()));
        assertRefused(() -> UserPermissionsQuery.of(user).withResourceTypes(List.of()));
        assertThrows(NullPointerException.class, () -> Resource.of("document", null));
        assertTrue(server.requests().isEmpty());
    }

    @Test
    void encodesKeysAndRefusesThoseThatAPathCannotHold() {
        server.then(reply(204, ""), reply(204, ""));
        permit.users().delete("john doe?");
        permit.users().delete("a%20b");
        assertEquals(
                List.of(
                        "DELETE /v2/facts/p/e/users/john%20doe%3F HTTP/1.1",
                        "DELETE /v2/facts/p/e/users/a%2520b HTTP/1.1"),
                server.requests().stream().map(StubServer.Request::line).toList());
        for (String key : List.of(" ", ".", "..", "a\\..\\b", "a/b")) {
            assertRefused(() -> permit.users().delete(key));
        }
        Permit.Builder builder = Permit.builder().apiKey("canary-canary-canary");
        try (Permit viaPdp = builder.pdpUrl(server.url()).factsViaPdp(true).build()) {
            for (String key : List.of("a\\b", "a?b", "a#b", "a\nb", "a%20b", "a;")) {
                assertRefused(() -> viaPdp.users().delete(key));
                assertRefused(() -> permit.withScope("p", key));
            }
        }
        assertEquals(2, server.requests().size());
    }

    @Test
    void leavesOutTenantsThatDeny() {
        String denied =
                """
                {"allowed_tenants": [
                  {"allow": true, "tenant": {"key": "acme", "attributes": {}}},
                  {"allow": false, "tenant": {"key": "globex", "attributes": {}}}]}
                """;
        server.then(reply(200, denied), reply(200, "{\"allowed_tenants\": [{\"allow\": true}]}"));
        User user = User.of("john");
        Resource document = Resource.of("document");
        List<TenantDetails> tenants = permit.checkInAllTenants(user, "read", document);
        assertEquals(List.of("acme"), tenants.stream().map(TenantDetails::key).toList());
        assertThrows(
                UnexpectedResponseException.class,
                () -> permit.checkInAllTenants(user, "read", document));
    }

    @Test
    void refusesSettingsThat2xAccepts() {
        String apiKey = "canary-canary-canary";
        assertRefused(() -> Permit.builder().apiKey("").build());
        assertRefused(() -> Permit.builder().apiKey("canary canary").build());
        assertRefused(
                () -> Permit.builder().apiKey(apiKey).waitForSync(Duration.ofSeconds(5)).build());
        for (String url :
                List.of(
                        "http://permit_pdp:7766",
                        "http://john:canary@localhost:7766",
                        "http://localhost:7766?a=b",
                        "http://localhost:7766#a")) {
            assertRefused(() -> Permit.builder().apiKey(apiKey).pdpUrl(url).build());
        }
    }

    @Test
    void refusesAnIncompleteReply() {
        server.then(reply(200, "{}"));
        assertThrows(UnexpectedResponseException.class, () -> permit.roles().get("editor"));
    }

    @Test
    void leavesTheLevelOfTheKeyToTheApi() {
        server.then(reply(403, "{}"));
        ProjectCreate project = ProjectCreate.builder("shop", "Shop").build();
        assertThrows(ForbiddenException.class, () -> permit.projects().create(project));
        assertEquals("POST /v2/projects HTTP/1.1", server.requests().get(0).line());
    }

    private static void assertRefused(Executable call) {
        assertThrows(IllegalArgumentException.class, call);
    }

    @Test
    void takesTextsInTheOrderOfTheGuide() {
        String group =
                """
                {"group_instance_key": "support", "group_tenant": "acme"}
                """;
        server.then(reply(200, group), reply(200, group));
        permit.groups()
                .assignUserToGroup("john", "support", GroupAssignUser.builder("acme").build());
        permit.groups()
                .assignRoleToGroup(
                        "support",
                        GroupAddRole.builder("editor", "budget", "document", "acme").build());
        assertEquals(
                "PUT /v2/schema/p/e/groups/support/users/john HTTP/1.1",
                server.requests().get(0).line());
        assertEquals(
                Map.of(
                        "role", "editor",
                        "resource", "document",
                        "resource_instance", "budget",
                        "tenant", "acme"),
                Bodies.object(server.requests().get(1).body()));
        assertEquals(
                Map.of("role", "editor", "user", "john", "tenant", "acme"),
                Bodies.object(
                        JsonOutput.write(
                                RoleAssignmentCreate.builder("editor", "john")
                                        .tenant("acme")
                                        .build(),
                                ModelAccess.codecs().encodeRoleAssignmentCreate())));
        assertEquals(
                Map.of("role", "editor", "user", "john", "tenant", "acme"),
                Bodies.object(
                        JsonOutput.write(
                                RoleAssignmentRemove.builder("editor", "john", "acme").build(),
                                ModelAccess.codecs().encodeRoleAssignmentRemove())));
        assertEquals(
                Map.of("key", "budget", "tenant", "acme", "resource", "document"),
                Bodies.object(
                        JsonOutput.write(
                                ResourceInstanceCreate.builder("budget", "document", "acme")
                                        .build(),
                                ModelAccess.codecs().encodeResourceInstanceCreate())));
    }

    @Test
    void logsAUserInToElements() {
        server.then(reply(200, "{\"redirect_url\": \"https://embed.example/login\"}"));
        ElementsLogin login = permit.elements().loginAs("john", "acme");
        if (login.error() != null) throw new Denied();
        String url = login.redirectUrl().reveal();
        assertEquals("https://embed.example/login", url);
        assertFalse(login.toString().contains("embed.example"));
    }

    @Test
    void refusesFactsThroughThePdpInAnotherScope() {
        String apiKey = "canary-canary-canary";
        String pdpUrl = server.url();
        try (Permit client =
                Permit.builder().apiKey(apiKey).pdpUrl(pdpUrl).factsViaPdp(true).build()) {
            Permit staging = client.withScope("my-project", "staging");
            assertThrows(
                    IllegalStateException.class,
                    () -> staging.resourceInstances().get("document:budget"));
        }
        assertTrue(server.requests().isEmpty());
    }

    @Test
    void syncsAUserAndListsItsRoles() {
        String user =
                """
                {"key": "john", %s}
                """
                        .formatted(COMMON);
        String viewer =
                """
                {"user": "john", "role": "viewer", "tenant": "acme", "user_id": "u",
                 "role_id": "r", "tenant_id": "t", %s}
                """
                        .formatted(COMMON);
        server.then(reply(201, user), reply(200, viewer), reply(200, "[" + viewer + "]"));
        List<String> roles = new ArrayList<>();
        UserSyncResult result =
                permit.users().sync(UserCreate.builder("john").email("john@example.com").build());
        if (result.created()) {
            permit.users()
                    .assignRole("john", UserRoleCreate.builder("viewer").tenant("acme").build());
        }
        for (RoleAssignmentRead assignment : permit.users().getAssignedRoles("john", "acme")) {
            roles.add(assignment.role());
        }
        assertEquals(List.of("viewer"), roles);
        assertEquals(
                Map.of("role", "viewer", "tenant", "acme"),
                Bodies.object(server.requests().get(1).body()));
        String line = server.requests().get(2).line();
        assertTrue(line.contains("user=john&tenant=acme"), line);
    }

    @Test
    void countsAUserAsNotNewAfterAFailedReply() {
        String user =
                """
                {"key": "john", %s}
                """
                        .formatted(COMMON);
        server.then(reply(503, "{}", "Retry-After: 0"), reply(200, user));
        assertFalse(permit.users().sync(UserCreate.builder("john").build()).created());
        assertEquals(2, server.requests().size());
    }

    @Test
    void takesNoNullInABuilder() {
        String user =
                """
                {"key": "john", %s}
                """
                        .formatted(COMMON);
        server.then(reply(200, user));
        String email = null;
        String firstName = "John";
        UserUpdate.Builder update = UserUpdate.builder();
        if (email != null) update.email(email);
        if (firstName != null) update.firstName(firstName);
        permit.users().update("john", update.build());
        assertEquals("{\"first_name\":\"John\"}", server.requests().get(0).body());
        assertThrows(NullPointerException.class, () -> UserCreate.builder("john").email(null));
        assertThrows(NullPointerException.class, () -> RoleListOptions.builder().search(null));
        assertRefused(() -> RoleAssignmentListOptions.builder().tenants(List.of("")));
    }

    @Test
    void filtersRoleAssignments() {
        List<String> users = new ArrayList<>();
        RoleAssignmentListOptions admins =
                RoleAssignmentListOptions.builder()
                        .tenants(List.of("acme"))
                        .roles(List.of("admin"))
                        .build();
        for (RoleAssignmentRead assignment : permit.roleAssignments().all(admins)) {
            users.add(assignment.user());
        }
        assertTrue(users.isEmpty());
        String line = server.requests().get(0).line();
        assertTrue(line.contains("role=admin&tenant=acme"), line);
    }

    @Test
    void waitsOnlyForCallsThatThePdpWaitsFor() {
        String apiKey = "canary-canary-canary";
        String pdpUrl = server.url();
        server.then(reply(204, ""));
        try (Permit client =
                Permit.builder()
                        .apiKey(apiKey)
                        .pdpUrl(pdpUrl)
                        .factsViaPdp(true)
                        .waitForSync(Duration.ofSeconds(5))
                        .build()) {
            client.users().delete("john");
            UsersService waiting = client.users().waitForSync(Duration.ofSeconds(5));
            assertThrows(IllegalStateException.class, () -> waiting.delete("john"));
        }
        assertEquals(1, server.requests().size());
        assertEquals("DELETE /facts/users/john HTTP/1.1", server.requests().get(0).line());
    }

    @Test
    void filtersTuples() {
        List<String> subjects = new ArrayList<>();
        RelationshipTupleListOptions options =
                RelationshipTupleListOptions.builder().objectKey("document:budget").build();
        for (RelationshipTupleRead tuple : permit.relationshipTuples().all(options)) {
            subjects.add(tuple.subject());
        }
        assertTrue(subjects.isEmpty());
        String line = server.requests().get(0).line();
        assertTrue(line.contains("object=document%3Abudget"), line);
    }

    @Test
    void sendsAFailedCheckAgain() {
        for (int i = 0; i < 4; i++) server.then(reply(503, "{}", "Retry-After: 0"));
        assertThrows(
                ServerException.class,
                () -> permit.check(User.of("john"), "read", Resource.of("document")));
        assertEquals(4, server.requests().size());
    }

    @Test
    void readsTheEnvironmentVariables() {
        Map<String, String> variables =
                Map.of(
                        "PERMIT_API_KEY", "canary-canary-canary",
                        "PERMIT_API_URL", "https://api.example",
                        "PERMIT_PDP_URL", "https://pdp.example");
        try (Permit client = Permit.builder().environment(variables::get).build()) {
            assertTrue(client.toString().contains("https://api.example"));
            assertTrue(client.toString().contains("https://pdp.example"));
        }
    }
}
