package io.permit.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.permit.client.internal.Route;
import io.permit.tools.SdkClasses;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.Reader;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The names that {@link PermitException#operation()} and the log show. Applications can filter by
 * them, so a change of one is a change of behaviour.
 */
class OperationNamesTest {
    private static final Pattern NAME = Pattern.compile("[a-z]+(_[a-z]+)*");
    private static final Pattern SERVER_ENDING =
            Pattern.compile(".*_(get|post|put|patch|delete|handler)");

    private static final String REQUESTS =
            "/v2/elements/{proj_id}/{env_id}/config/{elements_config_id}/access_requests";

    /**
     * The names of the SDK by route, for the operations whose ID comes from the code of a server.
     */
    private static final Map<String, String> OWN_NAMES =
            Map.ofEntries(
                    Map.entry("POST /allowed", "check"),
                    Map.entry("POST /allowed/bulk", "bulk_check"),
                    Map.entry("POST /allowed/all-tenants", "check_in_all_tenants"),
                    Map.entry("POST /allowed_url", "check_url"),
                    Map.entry("POST /user-tenants", "get_user_tenants"),
                    Map.entry("POST /user-permissions", "get_user_permissions"),
                    Map.entry("POST /authorized_users", "get_authorized_users"),
                    Map.entry("GET /local/role_assignments", "get_local_role_assignments"),
                    Map.entry("GET " + REQUESTS, "list_elements_access_requests"),
                    Map.entry(
                            "GET " + REQUESTS + "/{access_request_id}",
                            "get_elements_access_request"),
                    Map.entry("POST " + REQUESTS, "create_elements_access_request"),
                    Map.entry(
                            "PUT " + REQUESTS + "/{access_request_id}/approve",
                            "approve_elements_access_request"),
                    Map.entry(
                            "PUT " + REQUESTS + "/{access_request_id}/deny",
                            "deny_elements_access_request"),
                    Map.entry(
                            "PUT " + REQUESTS + "/{access_request_id}/cancel",
                            "cancel_elements_access_request"),
                    Map.entry(
                            "PATCH " + REQUESTS + "/{access_request_id}/reviewer",
                            "update_elements_access_request_reviewer"),
                    Map.entry("GET /.well-known/authzen-configuration", "authzen_metadata"),
                    Map.entry("POST /access/v1/evaluation", "authzen_evaluation"),
                    Map.entry("POST /access/v1/evaluations", "authzen_evaluations"),
                    Map.entry("POST /access/v1/search/subject", "authzen_search_subjects"),
                    Map.entry("POST /access/v1/search/resource", "authzen_search_resources"),
                    Map.entry("POST /access/v1/search/action", "authzen_search_actions"));

    private static List<Route> routes;

    /** The operation ID of each covered row of the registry, by method and path. */
    private static Map<String, String> ids;

    @BeforeAll
    static void read() throws Exception {
        routes = routes();
        ids = ids();
    }

    /** The routes in the fields of every class of the client. */
    private static List<Route> routes() throws Exception {
        List<Route> found = new ArrayList<>();
        try (Stream<Path> files = Files.list(SdkClasses.root().resolve("io/permit/client"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                String name = file.getFileName().toString().replace(".class", "");
                if (name.equals("package-info")) continue;
                for (Field field : Class.forName("io.permit.client." + name).getDeclaredFields()) {
                    if (field.getType() != Route.class) continue;
                    if (!Modifier.isStatic(field.getModifiers())) continue;
                    field.setAccessible(true);
                    found.add((Route) field.get(null));
                }
            }
        }
        return found;
    }

    private static Map<String, String> ids() throws Exception {
        Map<String, String> found = new TreeMap<>();
        try (Reader reader = Files.newBufferedReader(Path.of("api-specs/specs/operations.json"))) {
            JsonObject registry = JsonParser.parseReader(reader).getAsJsonObject();
            for (String section : List.of("api", "pdp")) {
                for (JsonElement element : registry.getAsJsonArray(section)) {
                    JsonObject row = element.getAsJsonObject();
                    if (!row.get("status").getAsString().equals("covered")) continue;
                    found.put(row.get("route").getAsString(), row.get("id").getAsString());
                }
            }
        }
        return found;
    }

    private static String key(Route route) {
        return route.method() + " " + route.template();
    }

    /**
     * Returns whether the ID comes from the code of a server: the name of a function with the path
     * and the method, or the name of a handler.
     */
    private static boolean isGenerated(String route, String id) {
        String end = route.substring(route.indexOf('/')).replaceAll("[^A-Za-z0-9]", "_");
        String method = route.substring(0, route.indexOf(' ')).toLowerCase(Locale.ROOT);
        return id.endsWith(end + "_" + method) || id.endsWith("_handler");
    }

    @Test
    void everyRouteIsACoveredRowOfTheRegistry() {
        Set<String> used = new HashSet<>();
        for (Route route : routes) used.add(key(route));
        Set<String> covered = new HashSet<>(ids.keySet());
        // The client makes these from the route of the API, and keeps its name.
        covered.removeIf(route -> route.contains(" /facts/"));
        assertEquals(covered, used);
    }

    @Test
    void everyNameIsReadableAndUnique() {
        Set<String> names = new HashSet<>();
        for (Route route : routes) {
            String name = route.operation();
            assertTrue(NAME.matcher(name).matches(), name);
            assertFalse(SERVER_ENDING.matcher(name).matches(), name);
            assertTrue(names.add(name), "Two operations have the name " + name);
        }
    }

    @Test
    void aNameIsTheOperationIdUnlessTheIdComesFromTheCodeOfAServer() {
        Map<String, String> own = new TreeMap<>();
        for (Route route : routes) {
            String id = ids.get(key(route));
            if (isGenerated(key(route), id)) {
                own.put(key(route), route.operation());
            } else {
                assertEquals(id, route.operation());
            }
        }
        assertEquals(OWN_NAMES, own);
    }
}
