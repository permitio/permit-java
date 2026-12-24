package io.permit.client.live;

import static io.permit.client.live.StandIn.list;
import static io.permit.client.live.StandIn.object;
import static io.permit.client.live.StandIn.text;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** The decisions of {@link StandIn}: roles in a tenant, and roles on one object. */
record StandInPdp(StandIn data) {
    JsonElement decide(String path, JsonElement body, Map<String, List<String>> query) {
        if (path.startsWith("/access/v1/") || path.startsWith("/.well-known/")) {
            return authZen(path, body);
        }
        return switch (path) {
            case "/allowed" -> check(body.getAsJsonObject());
            case "/allowed/bulk" -> {
                JsonArray decisions = new JsonArray();
                for (JsonElement check : body.getAsJsonArray()) {
                    decisions.add(check(check.getAsJsonObject()));
                }
                yield object("allow", decisions);
            }
            case "/allowed/all-tenants" -> allTenants(body.getAsJsonObject());
            case "/allowed_url" -> checkUrl(body.getAsJsonObject());
            case "/authorized_users" -> authorizedUsers(body.getAsJsonObject());
            case "/local/role_assignments" ->
                    StandIn.onPage(
                            query,
                            StandIn.matching(query, data.facts("role_assignments").values()));
            case "/user-tenants" -> userTenants(user(body));
            case "/user-permissions" -> userPermissions(body.getAsJsonObject());
            default -> throw new IllegalArgumentException("no route " + path);
        };
    }

    private JsonObject check(JsonObject body) {
        JsonObject resource = body.getAsJsonObject("resource");
        String action = text(body, "action");
        String type = text(resource, "type");
        String tenant = text(resource, "tenant");
        boolean allowed = allows(user(body), action, type, text(resource, "key"), tenant);
        JsonObject log =
                object(
                        "user_key", user(body),
                        "action", action,
                        "resource_type", type,
                        "tenant", tenant,
                        "decision", new JsonPrimitive(allowed));
        data.log(log);
        return decision(allowed);
    }

    private static JsonObject decision(boolean allowed) {
        return object("allow", new JsonPrimitive(allowed));
    }

    private static String user(JsonElement body) {
        return text(body.getAsJsonObject().getAsJsonObject("user"), "key");
    }

    private boolean allows(String user, String action, String type, String key, String tenant) {
        for (JsonObject assignment : data.facts("role_assignments").values()) {
            if (!text(assignment, "user").equals(user)) continue;
            String instance = text(assignment, "resource_instance");
            boolean applies =
                    instance.isEmpty()
                            ? text(assignment, "tenant").equals(tenant)
                            : instance.equals(type + ":" + key);
            if (applies && permissions(assignment).contains(type + ":" + action)) return true;
        }
        return false;
    }

    private TreeSet<String> permissions(JsonObject assignment) {
        String instance = text(assignment, "resource_instance");
        String type = instance.isEmpty() ? "" : instance.substring(0, instance.indexOf(':'));
        String roles = type.isEmpty() ? "roles" : "resources/" + type + "/roles";
        TreeSet<String> permissions = new TreeSet<>();
        JsonObject role = data.schema(roles).get(text(assignment, "role"));
        for (JsonElement permission : list(role, "permissions")) {
            String name = permission.getAsString();
            permissions.add(name.contains(":") ? name : type + ":" + name);
        }
        return permissions;
    }

    private JsonObject authorizedUsers(JsonObject body) {
        JsonObject resource = body.getAsJsonObject("resource");
        String tenant = text(resource, "tenant");
        String type = text(resource, "type");
        String object = type + ":" + text(resource, "key");
        JsonObject users = new JsonObject();
        for (JsonObject assignment : data.facts("role_assignments").values()) {
            String instance = text(assignment, "resource_instance");
            boolean applies =
                    instance.isEmpty()
                            ? text(assignment, "tenant").equals(tenant)
                            : instance.equals(object);
            String permission = type + ":" + text(body, "action");
            if (!applies || !permissions(assignment).contains(permission)) continue;
            String user = text(assignment, "user");
            String role = text(assignment, "role");
            list(users, user)
                    .add(
                            object(
                                    "user",
                                    user,
                                    "tenant",
                                    tenant,
                                    "resource",
                                    instance.isEmpty() ? "__tenant:" + tenant : object,
                                    "role",
                                    instance.isEmpty() ? role : type + "#" + role));
        }
        return object("resource", object, "tenant", tenant, "users", users);
    }

    // AuthZEN

    private JsonObject authZen(String path, JsonElement json) {
        JsonObject body = json.getAsJsonObject();
        return switch (path) {
            case "/.well-known/authzen-configuration" -> metadata();
            case "/access/v1/evaluation" -> evaluation(body);
            case "/access/v1/evaluations" -> {
                JsonArray decisions = new JsonArray();
                for (JsonElement question : list(body, "evaluations")) {
                    decisions.add(evaluation(question.getAsJsonObject()));
                }
                yield object("evaluations", decisions);
            }
            case "/access/v1/search/subject" -> {
                JsonObject query = object("action", name(body), "resource", resource(body));
                JsonArray found = new JsonArray();
                for (String user : authorizedUsers(query).getAsJsonObject("users").keySet()) {
                    found.add(object("type", "user", "id", user));
                }
                yield object("results", found);
            }
            case "/access/v1/search/resource", "/access/v1/search/action" -> {
                String user = text(body.getAsJsonObject("subject"), "id");
                String type = text(body.getAsJsonObject("resource"), "type");
                JsonArray found = new JsonArray();
                for (JsonObject assignment : data.facts("role_assignments").values()) {
                    String instance = text(assignment, "resource_instance");
                    if (!text(assignment, "user").equals(user)
                            || !instance.startsWith(type + ":")) {
                        continue;
                    }
                    if (path.endsWith("resource")) {
                        String id = instance.substring(type.length() + 1);
                        found.add(object("type", type, "id", id));
                    } else {
                        for (String action : permissions(assignment)) {
                            found.add(object("name", action));
                        }
                    }
                }
                yield object("results", found);
            }
            default -> throw new IllegalArgumentException("no route " + path);
        };
    }

    private static JsonObject metadata() {
        String pdp = "http://localhost:7766";
        return object(
                "policy_decision_point", pdp,
                "access_evaluation_endpoint", pdp + "/access/v1/evaluation",
                "access_evaluations_endpoint", pdp + "/access/v1/evaluations",
                "search_subject_endpoint", pdp + "/access/v1/search/subject",
                "search_resource_endpoint", pdp + "/access/v1/search/resource",
                "search_action_endpoint", pdp + "/access/v1/search/action");
    }

    private JsonObject evaluation(JsonObject question) {
        JsonObject resource = resource(question);
        boolean allowed =
                allows(
                        text(question.getAsJsonObject("subject"), "id"),
                        name(question),
                        text(resource, "type"),
                        text(resource, "key"),
                        text(resource, "tenant"));
        return object("decision", new JsonPrimitive(allowed));
    }

    private static String name(JsonObject question) {
        return text(question.getAsJsonObject("action"), "name");
    }

    /** The resource of a question, as a check names it. */
    private static JsonObject resource(JsonObject question) {
        JsonObject resource = question.getAsJsonObject("resource");
        JsonObject properties =
                resource.has("properties")
                        ? resource.getAsJsonObject("properties")
                        : new JsonObject();
        return object(
                "type", text(resource, "type"),
                "key", text(resource, "id"),
                "tenant", text(properties, "tenant"));
    }

    private JsonObject allTenants(JsonObject body) {
        JsonObject resource = body.getAsJsonObject("resource");
        JsonArray allowed = new JsonArray();
        for (String tenant : data.facts("tenants").keySet()) {
            if (allows(user(body), text(body, "action"), text(resource, "type"), "", tenant)) {
                JsonObject decision = decision(true);
                decision.add("tenant", tenant(tenant));
                allowed.add(decision);
            }
        }
        return object("allowed_tenants", allowed);
    }

    private static JsonObject tenant(String key) {
        return object("key", key, "attributes", new JsonObject());
    }

    private JsonObject checkUrl(JsonObject body) {
        for (JsonObject config : data.facts("proxy_configs").values()) {
            for (JsonElement element : list(config, "mapping_rules")) {
                JsonObject rule = element.getAsJsonObject();
                if (text(rule, "url").equals(text(body, "url"))
                        && text(rule, "http_method").equalsIgnoreCase(text(body, "http_method"))) {
                    String type = text(rule, "resource");
                    String tenant = text(body, "tenant");
                    return decision(allows(user(body), text(rule, "action"), type, "", tenant));
                }
            }
        }
        return decision(false);
    }

    private JsonArray userTenants(String user) {
        TreeSet<String> keys = new TreeSet<>();
        for (JsonObject assignment : data.facts("role_assignments").values()) {
            if (text(assignment, "user").equals(user)) keys.add(text(assignment, "tenant"));
        }
        JsonArray tenants = new JsonArray();
        for (String key : keys) tenants.add(tenant(key));
        return tenants;
    }

    private JsonObject userPermissions(JsonObject body) {
        JsonObject reply = new JsonObject();
        for (JsonObject assignment : data.facts("role_assignments").values()) {
            if (!text(assignment, "user").equals(user(body))) continue;
            String tenant = text(assignment, "tenant");
            String instance = text(assignment, "resource_instance");
            String object = instance.isEmpty() ? "__tenant:" + tenant : instance;
            String type = object.substring(0, object.indexOf(':'));
            if (!keeps(body, "tenants", tenant)
                    || !keeps(body, "resource_types", type)
                    || !keeps(body, "resources", object)) {
                continue;
            }
            JsonObject entry = object();
            if (instance.isEmpty()) entry.add("tenant", tenant(tenant));
            if (!instance.isEmpty()) {
                String key = object.substring(type.length() + 1);
                JsonObject resource = tenant(key);
                resource.addProperty("type", type);
                entry.add("resource", resource);
            }
            list(entry, "roles").add(assignment.get("role"));
            permissions(assignment).forEach(list(entry, "permissions")::add);
            reply.add(object, entry);
        }
        return reply;
    }

    private static boolean keeps(JsonObject body, String filter, String value) {
        return !body.has(filter) || list(body, filter).contains(new JsonPrimitive(value));
    }
}
