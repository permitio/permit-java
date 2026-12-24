package io.permit.client.live;

import static io.permit.client.live.StandIn.list;
import static io.permit.client.live.StandIn.object;
import static io.permit.client.live.StandIn.text;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** The users of {@link StandIn}, with the tenants that they are in and the roles that they have. */
record StandInUsers(StandIn data) {
    /** The field of a stored user with its tenants. No reply has it, as the spec does not. */
    private static final String TENANTS = "added_to_tenants";

    JsonElement answer(StandIn.Call call) {
        String tenant = call.keys().get("tenant_id");
        String user = call.keys().get("user_id");
        return switch (call.operation().id()) {
            case "create_tenant" -> createTenant(call.body());
            case "bulk_create_tenants" -> {
                createTenants(list(call.body(), "operations"));
                yield new JsonObject();
            }
            case "bulk_delete_tenants" -> removeAll("tenants", call.body());
            case "create_user" -> create(call.body());
            case "get_user" -> view(find("users", user).getValue());
            case "list_users" -> StandIn.page(call, views());
            case "replace_user" -> {
                boolean created = !data.facts("users").containsKey(user);
                if (created) data.answerWith(201);
                yield sync(call.body());
            }
            case "delete_user" -> remove(user);
            case "bulk_create_users" -> {
                list(call.body(), "operations").forEach(item -> create(item.getAsJsonObject()));
                yield new JsonObject();
            }
            case "bulk_replace_users" -> {
                list(call.body(), "operations").forEach(item -> sync(item.getAsJsonObject()));
                yield new JsonObject();
            }
            case "bulk_delete_users" -> removeAll("users", call.body());
            case "add_user_to_tenant" -> {
                String key = find("tenants", tenant).getKey();
                JsonObject added = sync(call.body());
                list(find("users", text(added, "key")).getValue(), TENANTS).add(key);
                yield added;
            }
            case "list_tenant_users" -> {
                String key = find("tenants", tenant).getKey();
                yield StandIn.page(call, views().stream().filter(view -> isIn(key, view)).toList());
            }
            case "delete_tenant_user" -> removeFromTenant(tenant, user);
            case "approve_user_invite" -> {
                data.get(call.parent()).addProperty("status", "approved");
                yield create(call.body());
            }
            case "assign_role" -> assign(call.body());
            case "assign_role_to_user" -> assign(withUser(call.body(), user));
            case "unassign_role" -> unassign(call.body());
            case "unassign_role_from_user" -> unassign(withUser(call.body(), user));
            case "bulk_assign_role" -> bulkAssign(call);
            case "bulk_unassign_role" -> {
                int before = assignments().size();
                for (JsonElement assignment : call.json().getAsJsonArray()) {
                    assignments().remove(assignmentKey(assignment.getAsJsonObject()));
                }
                yield object(
                        "assignments_removed", new JsonPrimitive(before - assignments().size()));
            }
            default -> throw new IllegalArgumentException("no " + call.operation().id());
        };
    }

    private Map.Entry<String, JsonObject> find(String collection, String keyOrId) {
        return data.find(StandIn.FACTS + collection, keyOrId);
    }

    private Map<String, JsonObject> assignments() {
        return data.facts("role_assignments");
    }

    private JsonObject createTenant(JsonElement body) {
        JsonObject tenant = body.getAsJsonObject();
        return data.add(StandIn.FACTS + "tenants", text(tenant, "key"), tenant);
    }

    /** Creates all of them, or none if one of them is there already. */
    private void createTenants(JsonArray tenants) {
        Set<String> before = Set.copyOf(data.facts("tenants").keySet());
        try {
            tenants.forEach(this::createTenant);
        } catch (StandIn.Refusal e) {
            data.facts("tenants").keySet().retainAll(before);
            throw e;
        }
    }

    private JsonObject create(JsonObject body) {
        JsonObject user = body.deepCopy();
        user.remove("role_assignments");
        data.add(StandIn.FACTS + "users", text(user, "key"), user);
        return sync(body);
    }

    private JsonObject sync(JsonObject body) {
        String key = text(body, "key");
        if (!data.facts("users").containsKey(key)) return create(body);
        JsonObject user = data.facts("users").get(key);
        for (Map.Entry<String, JsonElement> field : body.entrySet()) {
            if (!field.getKey().equals("role_assignments")) {
                user.add(field.getKey(), field.getValue());
            }
        }
        if (body.has("role_assignments")) {
            for (JsonElement role : list(body, "role_assignments")) {
                assign(withUser(role.getAsJsonObject(), key));
            }
        }
        return view(user);
    }

    private JsonElement removeAll(String collection, JsonObject body) {
        for (JsonElement ident : list(body, "idents")) {
            String key = ident.getAsString();
            if (!data.facts(collection).containsKey(key)) continue;
            if (collection.equals("users")) remove(key);
            if (collection.equals("tenants")) data.facts("tenants").remove(key);
        }
        return new JsonObject();
    }

    private JsonElement remove(String keyOrId) {
        String user = find("users", keyOrId).getKey();
        assignments().values().removeIf(assignment -> text(assignment, "user").equals(user));
        data.facts("users").remove(user);
        return null;
    }

    private JsonElement removeFromTenant(String tenantKeyOrId, String userKeyOrId) {
        String tenant = find("tenants", tenantKeyOrId).getKey();
        Map.Entry<String, JsonObject> user = find("users", userKeyOrId);
        if (!isIn(tenant, view(user.getValue()))) {
            throw new StandIn.Refusal(404, user.getKey() + " is not in " + tenant);
        }
        list(user.getValue(), TENANTS).remove(new JsonPrimitive(tenant));
        assignments()
                .values()
                .removeIf(assignment ->
                        text(assignment, "user").equals(user.getKey())
                                && text(assignment, "tenant").equals(tenant));
        if (list(view(user.getValue()), "associated_tenants").isEmpty()) remove(user.getKey());
        return null;
    }

    // Users as a reply shows them

    private List<JsonObject> views() {
        List<JsonObject> views = new ArrayList<>();
        data.facts("users").values().forEach(user -> views.add(view(user)));
        return views;
    }

    private JsonObject view(JsonObject user) {
        Map<String, JsonArray> roles = new TreeMap<>();
        for (JsonElement tenant : list(user, TENANTS)) {
            roles.put(tenant.getAsString(), new JsonArray());
        }
        for (JsonObject assignment : assignments().values()) {
            if (!text(assignment, "user").equals(text(user, "key"))) continue;
            JsonArray inTenant =
                    roles.computeIfAbsent(text(assignment, "tenant"), key -> new JsonArray());
            if (text(assignment, "resource_instance").isEmpty()) {
                inTenant.add(assignment.get("role"));
            }
        }
        JsonArray tenants = new JsonArray();
        roles.forEach((key, held) -> tenants.add(object("tenant", key, "roles", held)));
        JsonObject view = user.deepCopy();
        view.add("associated_tenants", tenants);
        return view;
    }

    boolean isMember(String userKeyOrId, String tenantKeyOrId) {
        return isIn(
                find("tenants", tenantKeyOrId).getKey(),
                view(find("users", userKeyOrId).getValue()));
    }

    private static boolean isIn(String tenant, JsonObject view) {
        for (JsonElement in : list(view, "associated_tenants")) {
            if (text(in.getAsJsonObject(), "tenant").equals(tenant)) return true;
        }
        return false;
    }

    // Role assignments

    private static JsonObject withUser(JsonObject role, String user) {
        JsonObject assignment = role.deepCopy();
        assignment.addProperty("user", user);
        return assignment;
    }

    JsonObject assign(JsonObject body) {
        find("users", text(body, "user"));
        find("tenants", text(body, "tenant"));
        String instance = text(body, "resource_instance");
        String roles = "roles";
        if (!instance.isEmpty()) {
            find("resource_instances", instance);
            roles = "resources/" + instance.substring(0, instance.indexOf(':')) + "/roles";
        }
        String role = text(body, "role");
        if (!data.schema(roles).containsKey(role)) throw new StandIn.Refusal(404, "no " + role);
        String key = assignmentKey(body);
        JsonObject known = assignments().get(key);
        return known != null ? known : data.add(StandIn.FACTS + "role_assignments", key, body);
    }

    private JsonElement unassign(JsonObject body) {
        if (assignments().remove(assignmentKey(body)) == null) {
            throw new StandIn.Refusal(404, "no such role assignment");
        }
        return null;
    }

    private JsonObject bulkAssign(StandIn.Call call) {
        boolean creates = call.query().get("missing_user_policy").contains("create");
        int before = assignments().size();
        for (JsonElement element : call.json().getAsJsonArray()) {
            JsonObject assignment = element.getAsJsonObject();
            String user = text(assignment, "user");
            if (creates && !data.facts("users").containsKey(user)) create(object("key", user));
            assign(assignment);
        }
        return object("assignments_created", new JsonPrimitive(assignments().size() - before));
    }

    private static String assignmentKey(JsonObject assignment) {
        return String.join(
                "|",
                text(assignment, "user"),
                text(assignment, "role"),
                text(assignment, "tenant"),
                text(assignment, "resource_instance"));
    }
}
