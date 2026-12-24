package io.permit.specs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Plants one mistake at a time in a copy of the committed files. */
class CheckSpecsTest {
    private static final String LIST_USERS = "GET /v2/facts/{proj_id}/{env_id}/users";

    @TempDir private Path specs;

    @BeforeEach
    void copyCommittedFiles() throws IOException {
        try (Stream<Path> files = Files.list(Path.of(System.getProperty("specs.dir")))) {
            for (Path file : files.toList()) {
                Files.copy(file, specs.resolve(file.getFileName()));
            }
        }
    }

    private void edit(String file, Consumer<JsonObject> change) throws IOException {
        JsonObject json = Json.read(specs.resolve(file));
        change.accept(json);
        Files.writeString(specs.resolve(file), Json.write(json));
    }

    private static JsonObject row(JsonObject registry, String section, String route) {
        for (var element : registry.getAsJsonArray(section)) {
            if (element.getAsJsonObject().get("route").getAsString().equals(route)) {
                return element.getAsJsonObject();
            }
        }
        throw new AssertionError("No row " + route);
    }

    private void assertOnlyProblem(String expected) throws IOException {
        List<String> problems = CheckSpecs.check(specs);
        assertEquals(1, problems.size(), problems::toString);
        assertTrue(problems.get(0).contains(expected), problems.get(0));
    }

    @Test
    void acceptsTheCommittedFiles() throws IOException {
        assertEquals(List.of(), CheckSpecs.check(specs));
    }

    @Test
    void reportsAnOperationWithoutARow() throws IOException {
        edit(
                "operations.json",
                json -> json.getAsJsonArray("api").remove(row(json, "api", LIST_USERS)));
        assertOnlyProblem("Missing row: " + LIST_USERS + " (list_users, ga)");
    }

    @Test
    void reportsANewOperationInARefreshedSpec() throws IOException {
        JsonObject spec = Json.read(PinnedSpecs.file(specs, PinnedSpecs.CONTROL_PLANE));
        spec.getAsJsonObject("paths")
                .add("/v2/new", Json.parse("{\"get\":{\"operationId\":\"new\",\"tags\":[]}}"));
        refresh(spec);
        assertOnlyProblem("Missing row: GET /v2/new (new, ga)");
    }

    @Test
    void reportsARowWhoseOperationIsGone() throws IOException {
        JsonObject spec = Json.read(PinnedSpecs.file(specs, PinnedSpecs.CONTROL_PLANE));
        spec.getAsJsonObject("paths").remove("/v2/audit-log-replay");
        refresh(spec);
        assertOnlyProblem("Stale row: POST /v2/audit-log-replay");
    }

    private static JsonObject listUsers(JsonObject spec) {
        return spec.getAsJsonObject("paths")
                .getAsJsonObject("/v2/facts/{proj_id}/{env_id}/users")
                .getAsJsonObject("get");
    }

    @Test
    void reportsAReplyThatBecameAList() throws IOException {
        JsonObject spec = Json.read(PinnedSpecs.file(specs, PinnedSpecs.CONTROL_PLANE));
        JsonObject content =
                listUsers(spec)
                        .getAsJsonObject("responses")
                        .getAsJsonObject("200")
                        .getAsJsonObject("content")
                        .getAsJsonObject("application/json");
        content.add(
                "schema",
                Json.parse(
                        "{\"type\":\"array\",\"items\":"
                                + "{\"$ref\":\"#/components/schemas/UserRead\"}}"));
        refresh(spec);
        assertOnlyProblem(LIST_USERS + ": reply is page, but the spec says list.");
    }

    @Test
    void reportsANewRequiredParameter() throws IOException {
        JsonObject spec = Json.read(PinnedSpecs.file(specs, PinnedSpecs.CONTROL_PLANE));
        listUsers(spec)
                .getAsJsonArray("parameters")
                .add(Json.parse("{\"in\":\"query\",\"name\":\"tenant\",\"required\":true}"));
        refresh(spec);
        assertOnlyProblem(LIST_USERS + ": requires is null, but the spec says query tenant.");
    }

    @Test
    void reportsAHeaderThatOnlyTheCloudPdpRequires() throws IOException {
        edit("operations.json", json -> row(json, "pdp", "POST /allowed").remove("requires"));
        assertOnlyProblem("the spec says header Authorization, header X-Request-ID.");
    }

    private void refresh(JsonObject spec) throws IOException {
        String name = PinnedSpecs.CONTROL_PLANE;
        JsonObject source = Json.read(PinnedSpecs.sources(specs)).getAsJsonObject(name);
        RefreshSpec.pin(specs, name, spec.toString(), source, "2026-01-01");
    }

    @Test
    void reportsAPdpRouteThatIsServedElsewhere() throws IOException {
        edit(
                "operations.json",
                json ->
                        row(json, "pdp", "POST /allowed_url")
                                .addProperty("servedBy", "container+cloud"));
        assertOnlyProblem("servedBy is container+cloud, but the spec says container.");
    }

    @Test
    void reportsADuplicateRow() throws IOException {
        edit(
                "operations.json",
                json -> {
                    JsonArray rows = json.getAsJsonArray("api");
                    rows.add(row(json, "api", "GET /v2/activity").deepCopy());
                });
        assertOnlyProblem("Duplicate row: GET /v2/activity");
    }

    @ParameterizedTest
    @CsvSource({
        "status, done, unknown status done",
        "status, , unknown status null",
        "id, get_users, 'id is get_users, but the spec says list_users'",
        "stage, early-access, 'stage is early-access, but the spec says ga'",
        "change, dropped, change must be kept or added",
        "method, , give a service and a method",
        "method, get, users.get already serves",
        "method, listAsync, 'method must not end in Async, which promises a CompletableFuture'",
        "reason, operator, only an excluded row has a reason",
        "reply, list, 'reply is list, but the spec says page'",
        "reply, , 'reply is null, but the spec says page'",
        "requires, query page, 'requires is query page, but the spec says null'",
        "color, red, unknown key color"
    })
    void reportsAWrongTargetedRow(String key, String value, String expected) throws IOException {
        editRow(LIST_USERS, key, value);
        assertOnlyProblem(expected);
    }

    @ParameterizedTest
    @CsvSource({
        "reason, , reason must be a key of reasons",
        "reason, because, reason must be a key of reasons",
        "method, list, an excluded row has no Java method",
        "reply, page, an excluded row has no reply and no requires",
        "requires, query page, an excluded row has no reply and no requires",
        "change, kept, change can only be dropped"
    })
    void reportsAWrongExcludedRow(String key, String value, String expected) throws IOException {
        editRow("GET /v2/activity", key, value);
        assertOnlyProblem(expected);
    }

    private void editRow(String route, String key, String value) throws IOException {
        edit(
                "operations.json",
                json -> {
                    if (value == null) {
                        row(json, "api", route).remove(key);
                    } else {
                        row(json, "api", route).addProperty(key, value);
                    }
                });
    }

    @Test
    void reportsALocalFactsRouteWithAnotherMethod() throws IOException {
        edit(
                "operations.json",
                json -> row(json, "pdp", "POST /facts/users").addProperty("method", "add"));
        assertOnlyProblem("must name the same method as POST /v2/facts/{proj_id}/{env_id}/users");
    }

    /**
     * Names that differ from the Go SDK's, because of 2.x or because of what Async means in Java.
     */
    @ParameterizedTest
    @CsvSource({
        "copy_environment_async, environments.startCopy",
        "get_copy_environment_async_result, environments.getCopyResult",
        "list_tenant_users, tenants.listTenantUsers",
        "assign_role_to_group, groups.assignRoleToGroup",
        "remove_role_from_group, groups.removeRoleFromGroup",
        "assign_user_to_group, groups.assignUserToGroup",
        "remove_user_from_group, groups.removeUserFromGroup",
        "create_implicit_grant, resourceRoles.createRoleDerivation",
        "delete_implicit_grant, resourceRoles.deleteRoleDerivation",
        "update_implicit_grants_conditions, resourceRoles.updateRoleDerivationConditions"
    })
    void keepsTheAgreedJavaNames(String id, String expected) throws IOException {
        List<String> names = new ArrayList<>();
        for (var element : CheckSpecs.registry(specs).getAsJsonArray("api")) {
            JsonObject row = element.getAsJsonObject();
            if (row.get("id").getAsString().equals(id)) {
                names.add(Json.text(row, "service") + "." + Json.text(row, "method"));
            }
        }
        assertEquals(List.of(expected), names);
    }

    @Test
    void reportsAnUnusedReason() throws IOException {
        edit(
                "operations.json",
                json -> json.getAsJsonObject("reasons").addProperty("spare", "Not used."));
        assertOnlyProblem("No row uses the reason spare.");
    }

    @Test
    void reportsANullableRequestFieldWithoutARecord() throws IOException {
        edit("behaviour.json", json -> json.getAsJsonArray("nulls").remove(0));
        assertOnlyProblem("is nullable in a request. Record what null does.");
    }

    @Test
    void reportsASpecEditedByHand() throws IOException {
        edit("pdp-cloud.json", json -> json.getAsJsonObject("info").addProperty("title", "Edited"));
        assertOnlyProblem("pdp-cloud.json does not match its SHA-256");
    }

    @Test
    void refreshKeepsTheRecordWhenOnlyExamplesChanged() throws IOException {
        String name = PinnedSpecs.CONTROL_PLANE;
        String record = Files.readString(PinnedSpecs.sources(specs));
        JsonObject spec = Json.read(PinnedSpecs.file(specs, name));
        spec.getAsJsonObject("info").addProperty("example", "new");
        JsonObject source = Json.parse(record).getAsJsonObject(name);
        assertEquals(
                "unchanged", RefreshSpec.pin(specs, name, spec.toString(), source, "2026-01-01"));
        assertEquals(record, Files.readString(PinnedSpecs.sources(specs)));
    }
}
