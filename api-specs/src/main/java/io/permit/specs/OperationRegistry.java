package io.permit.specs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Compares operations.json, the SDK's decision for every operation, with the corrected specs. */
final class OperationRegistry {
    static final String API = "api";
    static final String PDP = "pdp";

    private static final Set<String> DOCUMENT_KEYS = Set.of("reasons", API, PDP);
    private static final Set<String> ROW_KEYS =
            Set.of(
                    "route",
                    "id",
                    "stage",
                    "servedBy",
                    "reply",
                    "requires",
                    "status",
                    "change",
                    "service",
                    "method",
                    "noMethod",
                    "reason",
                    "note");
    private static final String LOCAL_FACTS = "/facts/";
    private static final String API_FACTS = "/v2/facts/{proj_id}/{env_id}/";

    private final JsonObject reasons;
    private final Map<String, Map<String, Expected>> expected;
    private final Map<String, Map<String, JsonObject>> rows = new LinkedHashMap<>();
    private final List<String> problems = new ArrayList<>();

    /** What the specs say about a route. servedBy is null outside the PDP. */
    private record Expected(Operation operation, String servedBy, Contract contract) {}

    private OperationRegistry(JsonObject registry, Map<String, JsonObject> specs) {
        reasons = registry.getAsJsonObject("reasons");
        expected = Map.of(API, apiOperations(specs), PDP, pdpOperations(specs));
    }

    /** Returns each way in which the registry does not match the specs, or an empty list. */
    static List<String> check(JsonObject registry, Map<String, JsonObject> specs) {
        if (!registry.keySet().equals(DOCUMENT_KEYS)) {
            return List.of("operations.json must have exactly the keys api, pdp and reasons.");
        }
        OperationRegistry check = new OperationRegistry(registry, specs);
        check.checkSection(registry, API);
        check.checkSection(registry, PDP);
        check.checkJavaMethods();
        check.checkReasonsAreUsed();
        return check.problems;
    }

    /** Returns the routes of a section that the SDK sends or is to send. */
    static Set<String> targetedRoutes(JsonObject registry, String section) {
        Set<String> routes = new HashSet<>();
        for (JsonElement element : registry.getAsJsonArray(section)) {
            JsonObject row = element.getAsJsonObject();
            if (!"excluded".equals(Json.text(row, "status"))) {
                routes.add(Json.text(row, "route"));
            }
        }
        return routes;
    }

    /** Returns the rows for the API by their route. */
    static Map<String, JsonObject> rowsByRoute(JsonObject registry) {
        Map<String, JsonObject> rows = new TreeMap<>();
        for (JsonElement element : registry.getAsJsonArray(API)) {
            rows.put(Json.text(element.getAsJsonObject(), "route"), element.getAsJsonObject());
        }
        return rows;
    }

    /** Counts the rows, for the build log. */
    static String summary(JsonObject registry) {
        Map<String, Integer> targeted = new TreeMap<>();
        int excluded = 0;
        int dropped = 0;
        for (String section : List.of(API, PDP)) {
            for (JsonElement element : registry.getAsJsonArray(section)) {
                JsonObject row = element.getAsJsonObject();
                if (Json.text(row, "status").equals("excluded")) {
                    excluded++;
                    dropped += row.has("change") ? 1 : 0;
                    continue;
                }
                for (String field : List.of("status", "stage", "change")) {
                    targeted.merge(Json.text(row, field), 1, Integer::sum);
                }
            }
        }
        int target = targeted.getOrDefault("kept", 0) + targeted.getOrDefault("added", 0);
        return "%d operations: %d for the SDK %s, %d excluded (%d of them in 2.x)"
                .formatted(target + excluded, target, targeted, excluded, dropped);
    }

    private static Map<String, Expected> apiOperations(Map<String, JsonObject> specs) {
        return operations(specs.get(PinnedSpecs.CONTROL_PLANE), null);
    }

    private static Map<String, Expected> operations(JsonObject spec, String servedBy) {
        Map<String, Expected> operations = new LinkedHashMap<>();
        for (Operation operation : Operation.of(spec)) {
            Contract contract = new Contract();
            contract.add(operation.definition(), spec);
            operations.put(operation.route(), new Expected(operation, servedBy, contract));
        }
        return operations;
    }

    /**
     * Merges both PDPs. The container's operation wins, because it serves every route. The contract
     * is that of both, because the client does not know which PDP it calls.
     */
    private static Map<String, Expected> pdpOperations(Map<String, JsonObject> specs) {
        Map<String, Expected> operations =
                operations(specs.get(PinnedSpecs.PDP_CONTAINER), "container");
        JsonObject cloudSpec = specs.get(PinnedSpecs.PDP_CLOUD);
        operations(cloudSpec, "cloud")
                .forEach((route, cloud) -> {
                    Expected container = operations.get(route);
                    if (container == null) {
                        operations.put(route, cloud);
                        return;
                    }
                    container.contract().add(cloud.operation().definition(), cloudSpec);
                    operations.put(
                            route,
                            new Expected(
                                    container.operation(),
                                    "container+cloud",
                                    container.contract()));
                });
        return operations;
    }

    private void checkSection(JsonObject registry, String section) {
        Map<String, JsonObject> found = new LinkedHashMap<>();
        rows.put(section, found);
        for (JsonElement element : registry.getAsJsonArray(section)) {
            JsonObject row = element.getAsJsonObject();
            String route = Json.text(row, "route");
            if (found.put(route, row) != null) {
                problems.add("Duplicate row: " + route);
            }
            Expected spec = expected.get(section).get(route);
            if (spec == null) {
                problems.add("Stale row: " + route + " is not in the " + section + " spec.");
            } else {
                checkFact(row, "id", spec.operation().id());
                checkFact(row, "stage", spec.operation().stage());
                checkFact(row, "servedBy", spec.servedBy());
                if (!"excluded".equals(Json.text(row, "status"))) {
                    checkFact(row, "reply", spec.contract().reply());
                    checkFact(row, "requires", spec.contract().requires());
                }
            }
            checkDecision(row, route);
        }
        expected.get(section)
                .forEach((route, spec) -> {
                    if (!found.containsKey(route)) {
                        problems.add(
                                "Missing row: "
                                        + route
                                        + " ("
                                        + spec.operation().id()
                                        + ", "
                                        + spec.operation().stage()
                                        + ") has no row in operations.json. Decide whether"
                                        + " the SDK covers it.");
                    }
                });
    }

    private void checkFact(JsonObject row, String key, String value) {
        String actual = Json.text(row, key);
        if (value == null ? actual != null : !value.equals(actual)) {
            problems.add(
                    Json.text(row, "route")
                            + ": "
                            + key
                            + " is "
                            + actual
                            + ", but the spec says "
                            + value
                            + ".");
        }
    }

    private void checkDecision(JsonObject row, String route) {
        for (String key : row.keySet()) {
            if (!ROW_KEYS.contains(key)) {
                problems.add(route + ": unknown key " + key + ".");
            }
        }
        String status = Json.text(row, "status");
        String change = Json.text(row, "change");
        if ("planned".equals(status) || "covered".equals(status)) {
            boolean named = row.has("service") && row.has("method");
            boolean partlyNamed = row.has("service") || row.has("method");
            if (row.has("noMethod") ? partlyNamed : !named) {
                problems.add(route + ": give a service and a method, or noMethod with why.");
            }
            if (row.has("method") && Json.text(row, "method").endsWith("Async")) {
                problems.add(
                        route
                                + ": method must not end in Async, which promises a"
                                + " CompletableFuture.");
            }
            if (row.has("reason")) {
                problems.add(route + ": only an excluded row has a reason.");
            }
            if (!"kept".equals(change) && !"added".equals(change)) {
                problems.add(route + ": change must be kept or added, not " + change + ".");
            }
        } else if ("excluded".equals(status)) {
            String reason = Json.text(row, "reason");
            if (reason == null || !reasons.has(reason)) {
                problems.add(route + ": reason must be a key of reasons, not " + reason + ".");
            }
            if (row.has("service") || row.has("method") || row.has("noMethod")) {
                problems.add(route + ": an excluded row has no Java method.");
            }
            if (row.has("reply") || row.has("requires")) {
                problems.add(route + ": an excluded row has no reply and no requires.");
            }
            if (change != null && !change.equals("dropped")) {
                problems.add(route + ": an excluded row's change can only be dropped.");
            }
        } else {
            problems.add(
                    route + ": unknown status " + status + ". Use planned, covered or excluded.");
        }
    }

    /** One Java method serves one operation, except that facts have a second route on the PDP. */
    private void checkJavaMethods() {
        Map<String, String> routes = new HashMap<>();
        for (Map<String, JsonObject> section : rows.values()) {
            section.forEach((route, row) -> {
                if (!row.has("service") || !row.has("method")) {
                    return;
                }
                String name = javaName(row);
                String apiRoute = route.replace(" " + LOCAL_FACTS, " " + API_FACTS);
                if (!apiRoute.equals(route)) {
                    JsonObject api = rows.get(API).get(apiRoute);
                    if (api == null || !name.equals(javaName(api))) {
                        problems.add(route + ": must name the same method as " + apiRoute + ".");
                    }
                    return;
                }
                String other = routes.putIfAbsent(name, route);
                if (other != null) {
                    problems.add(route + ": " + name + " already serves " + other + ".");
                }
            });
        }
    }

    private static String javaName(JsonObject row) {
        return Json.text(row, "service") + "." + Json.text(row, "method");
    }

    private void checkReasonsAreUsed() {
        Set<String> used = new HashSet<>();
        rows.values().forEach(s -> s.values().forEach(row -> used.add(Json.text(row, "reason"))));
        for (String reason : reasons.keySet()) {
            if (!used.contains(reason)) {
                problems.add("No row uses the reason " + reason + ".");
            }
        }
    }
}
