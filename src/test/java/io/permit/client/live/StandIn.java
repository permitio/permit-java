package io.permit.client.live;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import io.permit.client.internal.StubServer;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Permit in memory, for the live scenarios of a run without credentials. It keeps what a request
 * creates under the path of the request, and the pinned spec gives the shape of each reply. It
 * shows that a scenario can pass, and not that Permit behaves this way: only a live run does.
 */
final class StandIn implements StubServer.Handler {
    static final String PROJECT = "11111111111141118111111111111111";
    static final String ENVIRONMENT = "22222222222242228222222222222222";
    static final String ENVIRONMENT_KEY = "stand-in";
    static final String API_KEY = "stand-in-environment-key";
    static final String PROJECT_API_KEY = "stand-in-project-key";

    private static final String ORGANIZATION = "33333333333343338333333333333333";
    private static final String SCHEMA = "/v2/schema/" + PROJECT + "/" + ENVIRONMENT + "/";
    static final String FACTS = "/v2/facts/" + PROJECT + "/" + ENVIRONMENT + "/";
    private static final String CONFIGS = "/v2/elements/" + PROJECT + "/" + ENVIRONMENT + "/config";
    private static final String PDPS = "/v2/pdps/" + PROJECT + "/" + ENVIRONMENT + "/";
    private static final String ENVIRONMENTS = "/v2/projects/" + PROJECT + "/envs";

    /** How the name of a query parameter starts that filters by an attribute. */
    private static final String ATTRIBUTE = "attr_";

    /** The query parameters that have another name than the field that they filter. */
    private static final Map<String, String> FIELDS = Map.of("users", "user_key");

    private final SpecSchemas schemas;
    private final List<Operation> operations = new ArrayList<>();

    /** The status of the reply to the current request, if it is not refused. */
    private int replyStatus;

    /** The items by the path of their collection, and then by their key. */
    private final Map<String, Map<String, JsonObject>> collections = new HashMap<>();

    record Operation(String id, String method, List<String> path, JsonObject spec) {
        boolean matches(String verb, List<String> segments) {
            if (!method.equals(verb) || path.size() != segments.size()) return false;
            for (int i = 0; i < path.size(); i++) {
                if (!isKey(path.get(i)) && !path.get(i).equals(segments.get(i))) return false;
            }
            return true;
        }

        long keys() {
            return path.stream().filter(Operation::isKey).count();
        }

        static boolean isKey(String segment) {
            return segment.startsWith("{");
        }
    }

    /** A request to the API, with its keys by the name that the spec gives them. */
    record Call(
            Operation operation,
            String path,
            Map<String, String> keys,
            Map<String, List<String>> query,
            JsonElement json,
            String apiKey) {
        JsonObject body() {
            return json.getAsJsonObject();
        }

        String parent() {
            return path.substring(0, path.lastIndexOf('/'));
        }

        String last() {
            return path.substring(path.lastIndexOf('/') + 1);
        }
    }

    static final class Refusal extends RuntimeException {
        private static final long serialVersionUID = 1;
        private final int status;

        Refusal(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    StandIn(Path specFile) throws IOException {
        JsonObject spec = JsonParser.parseString(Files.readString(specFile)).getAsJsonObject();
        this.schemas = new SpecSchemas(spec);
        JsonObject paths = spec.getAsJsonObject("paths");
        for (String path : paths.keySet()) {
            JsonObject methods = paths.getAsJsonObject(path);
            for (String method : methods.keySet()) {
                if (!methods.get(method).isJsonObject()) continue;
                JsonObject operation = methods.getAsJsonObject(method);
                if (!operation.has("operationId")) continue;
                operations.add(
                        new Operation(
                                text(operation, "operationId"),
                                method.toUpperCase(Locale.ROOT),
                                List.of(path.substring(1).split("/")),
                                operation));
            }
        }
        // A route with a fixed segment wins over one with a key in its place.
        operations.sort(Comparator.comparingLong(Operation::keys));
        add("/v2/projects", PROJECT, object("id", PROJECT, "key", "stand-in", "name", "Stand-in"));
        add(
                ENVIRONMENTS,
                ENVIRONMENT_KEY,
                object("id", ENVIRONMENT, "key", ENVIRONMENT_KEY, "name", "Stand-in"));
        add(FACTS + "tenants", "default", object("key", "default", "name", "Default"));
        add(PDPS + "configs", "pdp", object("name", "Default PDP config"));
    }

    @Override
    public synchronized boolean handle(StubServer.Request request, OutputStream out)
            throws IOException, InterruptedException {
        int status;
        replyStatus = 200;
        JsonElement reply;
        try {
            String[] line = request.line().split(" ");
            String[] target = line[1].split("\\?", 2);
            String body = request.body();
            JsonElement json = body.isEmpty() ? new JsonObject() : JsonParser.parseString(body);
            String apiKey = request.headers().get("authorization").substring("Bearer ".length());
            String path = target[0];
            if (path.startsWith("/facts/")) path = FACTS + path.substring("/facts/".length());
            reply =
                    path.startsWith("/v2/")
                            ? api(line[0], path, target.length > 1 ? target[1] : "", json, apiKey)
                            : new StandInPdp(this)
                                    .decide(path, json, query(target.length > 1 ? target[1] : ""));
            status = replyStatus;
        } catch (Refusal refusal) {
            status = refusal.status;
            reply = object("message", refusal.getMessage(), "error_code", "STAND_IN");
        } catch (RuntimeException e) {
            // A client would wait for a reply that never comes.
            status = 418;
            reply = object("message", "the stand-in failed: " + e);
        }
        if (reply == null) return StubServer.reply(204, "").handle(request, out);
        return StubServer.reply(status, reply.toString(), "Content-Type: application/json")
                .handle(request, out);
    }

    private JsonElement api(
            String method, String path, String queryText, JsonElement body, String apiKey) {
        List<String> segments = new ArrayList<>();
        for (String segment : path.substring(1).split("/")) segments.add(decode(segment));
        if (path.equals("/v2/auth/elements_login_as")) return login(body.getAsJsonObject());
        Operation operation =
                operations.stream()
                        .filter(known -> known.matches(method, segments))
                        .findFirst()
                        .orElseThrow(() -> new Refusal(404, "no route " + method + " " + path));
        if (path.startsWith("/v2/projects") && !apiKey.equals(PROJECT_API_KEY)) {
            throw new Refusal(403, "an environment-level key cannot do this");
        }
        checkBody(operation.spec(), body);
        Map<String, String> keys = new HashMap<>();
        for (int i = 0; i < segments.size(); i++) {
            String name = operation.path().get(i);
            if (Operation.isKey(name)) {
                keys.put(name.substring(1, name.length() - 1), segments.get(i));
            }
        }
        Call call =
                new Call(
                        operation,
                        "/" + String.join("/", segments),
                        keys,
                        query(queryText),
                        body,
                        apiKey);
        JsonElement reply = answer(call);
        if (reply == null && operation.spec().getAsJsonObject("responses").has("204")) {
            return null;
        }
        JsonObject schema = replySchema(operation.spec());
        return schema == null ? null : schemas.fill(schema, reply, "reply");
    }

    private void checkBody(JsonObject operation, JsonElement body) {
        if (!operation.has("requestBody")) return;
        JsonObject schema = jsonSchema(operation.getAsJsonObject("requestBody"));
        String problem = schemas.problem(schema, body, "body");
        if (problem != null) throw new Refusal(422, problem);
    }

    private static JsonObject replySchema(JsonObject operation) {
        JsonObject responses = operation.getAsJsonObject("responses");
        for (String status : responses.keySet()) {
            if (status.startsWith("2")) return jsonSchema(responses.getAsJsonObject(status));
        }
        return null;
    }

    private static JsonObject jsonSchema(JsonObject part) {
        if (!part.has("content")) return null;
        JsonObject json = part.getAsJsonObject("content").getAsJsonObject("application/json");
        return json == null ? null : json.getAsJsonObject("schema");
    }

    private JsonElement answer(Call call) {
        String id = call.operation().id();
        if (id.contains("access_request") || id.contains("operation_approval")) {
            return request(call);
        }
        if (id.contains("_group") && !id.contains("action_group")) return group(call);
        return switch (id) {
            case "get_api_key_scope" -> scope(call.apiKey());
            case "get_environment_api_key" ->
                    object("secret", API_KEY, "environment_id", ENVIRONMENT);
            case "get_role_ancestors", "get_resource_role_ancestors" ->
                    object("roles", extended(call, true));
            case "get_role_descendants", "get_resource_role_descendants" ->
                    object("roles", extended(call, false));
            case "assign_permissions_to_role", "assign_permissions_to_resource_role" -> {
                // Permit returns permissions in any order, so the new ones are not last here.
                JsonArray permissions = list(call.body(), "permissions").deepCopy();
                for (JsonElement old : list(owner(call), "permissions")) {
                    if (!permissions.contains(old)) permissions.add(old);
                }
                owner(call).add("permissions", permissions);
                yield owner(call);
            }
            case "remove_permissions_from_role", "remove_permissions_from_resource_role" -> {
                JsonArray permissions = list(owner(call), "permissions");
                list(call.body(), "permissions").forEach(permissions::remove);
                yield owner(call);
            }
            case "create_implicit_grant" -> {
                list(grants(owner(call)), "users_with_role").add(call.body());
                yield call.body();
            }
            case "delete_implicit_grant" -> {
                list(grants(owner(call)), "users_with_role").remove(call.body());
                yield null;
            }
            case "update_implicit_grants_conditions" -> {
                JsonObject role = get(call.parent().substring(0, call.parent().lastIndexOf('/')));
                grants(role).add("when", call.body());
                yield call.body();
            }
            case "bulk_create_or_replace_roles" -> replaceRoles(call.body());
            case "create_condition_set" -> {
                checkConditions(call.body());
                yield generic(call);
            }
            case "get_condition_set_ancestors" -> parents(call, true);
            case "get_condition_set_descendants" -> parents(call, false);
            case "assign_set_permissions" -> {
                JsonArray rules = new JsonArray();
                rules.add(add(call.path(), ruleKey(call.body()), call.body()));
                yield rules;
            }
            case "unassign_set_permissions" -> remove(call.path(), ruleKey(call.body()));
            case "create_tenant",
                    "bulk_create_tenants",
                    "bulk_delete_tenants",
                    "create_user",
                    "get_user",
                    "list_users",
                    "replace_user",
                    "delete_user",
                    "bulk_create_users",
                    "bulk_replace_users",
                    "bulk_delete_users",
                    "add_user_to_tenant",
                    "list_tenant_users",
                    "delete_tenant_user",
                    "approve_user_invite",
                    "assign_role",
                    "assign_role_to_user",
                    "unassign_role",
                    "unassign_role_from_user",
                    "bulk_assign_role",
                    "bulk_unassign_role" ->
                    new StandInUsers(this).answer(call);
            case "create_user_invite" -> add(call.path(), SpecSchemas.newId(), call.body());
            case "create_resource_instance" -> createInstance(call.body());
            case "bulk_replace_resource_instances" -> {
                for (JsonElement item : list(call.body(), "operations")) {
                    JsonObject instance = item.getAsJsonObject();
                    items(FACTS + "resource_instances").remove(instanceKey(instance));
                    createInstance(instance);
                }
                yield new JsonObject();
            }
            case "bulk_delete_resource_instances" -> {
                for (JsonElement instance : list(call.body(), "idents")) {
                    remove(FACTS + "resource_instances", instance.getAsString());
                }
                yield new JsonObject();
            }
            case "create_relationship_tuple" -> createTuple(call.body());
            case "delete_relationship_tuple" -> removeTuple(call.body());
            case "bulk_create_relationship_tuples" -> {
                for (JsonElement tuple : list(call.body(), "operations")) {
                    createTuple(tuple.getAsJsonObject());
                }
                yield new JsonObject();
            }
            case "bulk_delete_relationship_tuples" -> {
                for (JsonElement tuple : list(call.body(), "idents")) {
                    removeTuple(tuple.getAsJsonObject());
                }
                yield new JsonObject();
            }
            case "list_relationship_tuples_detailed",
                    "list_resource_instances_detailed",
                    "list_role_assignments_detailed" ->
                    page(call, items(call.parent()).values());
            case "delete_elements_config" -> remove(CONFIGS, call.last());
            case "create_proxy_config" -> {
                JsonObject config = call.body().deepCopy();
                if (!config.has("auth_mechanism")) config.addProperty("auth_mechanism", "Bearer");
                yield add(call.path(), text(config, "key"), config);
            }
            case "refresh_environment_pdp_data", "refresh_pdp_data" -> refresh(call);
            case "stats_environments" -> {
                JsonObject environment = get(call.parent()).deepCopy();
                JsonArray configs = new JsonArray();
                items(PDPS + "configs").values().forEach(configs::add);
                environment.add("pdp_configs", configs);
                yield environment;
            }
            case "copy_environment" -> copy(call);
            case "copy_environment_async" ->
                    object("task_id", text(copy(call), "id"), "status", "processing");
            case "get_copy_environment_async_result" -> {
                String task = call.keys().get("task_id");
                JsonObject result = object("task_id", task, "status", "success");
                result.add("result", get(ENVIRONMENTS + "/" + task));
                yield result;
            }
            default -> generic(call);
        };
    }

    private JsonElement generic(Call call) {
        List<String> path = call.operation().path();
        boolean ofItem = Operation.isKey(path.get(path.size() - 1));
        return switch (call.operation().method()) {
            case "GET" -> ofItem ? get(call.path()) : page(call, items(call.path()).values());
            case "POST" -> add(call.path(), text(call.body(), "key"), call.body());
            case "PATCH" -> {
                JsonObject item = get(call.path());
                call.body().entrySet().forEach(field -> item.add(field.getKey(), field.getValue()));
                yield item;
            }
            case "PUT" -> {
                JsonObject old = get(call.path());
                String key = text(old, "key");
                items(call.parent()).remove(key);
                JsonObject item = call.body().deepCopy();
                for (String kept : List.of("id", "key", "created_at"))
                    item.add(kept, old.get(kept));
                yield add(call.parent(), key, item);
            }
            case "DELETE" -> remove(call.parent(), call.last());
            default -> throw new Refusal(405, "no " + call.operation().method());
        };
    }

    // Items

    Map<String, JsonObject> items(String collection) {
        return collections.computeIfAbsent(collection, path -> new LinkedHashMap<>());
    }

    Map<String, JsonObject> facts(String collection) {
        return items(FACTS + collection);
    }

    Map<String, JsonObject> schema(String collection) {
        return items(SCHEMA + collection);
    }

    void answerWith(int status) {
        replyStatus = status;
    }

    void log(JsonObject decision) {
        decision.addProperty("id", SpecSchemas.newId());
        add(PDPS + "audit_logs", text(decision, "id"), decision);
    }

    JsonObject add(String collection, String key, JsonObject value) {
        if (items(collection).containsKey(key)) throw new Refusal(409, key + " is there already");
        JsonObject item = value.deepCopy();
        JsonObject common =
                object(
                        "id",
                        SpecSchemas.newId(),
                        "organization_id",
                        ORGANIZATION,
                        "project_id",
                        PROJECT,
                        "environment_id",
                        ENVIRONMENT,
                        "created_at",
                        "2026-01-01T00:00:00+00:00",
                        "updated_at",
                        "2026-01-01T00:00:00+00:00");
        for (String field : common.keySet()) {
            if (!item.has(field)) item.add(field, common.get(field));
        }
        items(collection).put(key, item);
        return item;
    }

    JsonObject get(String path) {
        int slash = path.lastIndexOf('/');
        return find(path.substring(0, slash), path.substring(slash + 1)).getValue();
    }

    Map.Entry<String, JsonObject> find(String collection, String keyOrId) {
        for (Map.Entry<String, JsonObject> item : items(collection).entrySet()) {
            if (item.getKey().equals(keyOrId) || text(item.getValue(), "id").equals(keyOrId)) {
                return item;
            }
        }
        throw new Refusal(404, "no " + keyOrId + " in " + collection);
    }

    private JsonElement remove(String collection, String keyOrId) {
        items(collection).remove(find(collection, keyOrId).getKey());
        return null;
    }

    static JsonArray onPage(Map<String, List<String>> query, JsonArray found) {
        int page = Integer.parseInt(query.getOrDefault("page", List.of("1")).get(0));
        int size = pageSize(query);
        JsonArray items = new JsonArray();
        for (int i = (page - 1) * size; i < Math.min(page * size, found.size()); i++) {
            items.add(found.get(i));
        }
        return items;
    }

    private static int pageSize(Map<String, List<String>> query) {
        return Integer.parseInt(query.getOrDefault("per_page", List.of("30")).get(0));
    }

    static JsonElement page(Call call, Iterable<JsonObject> all) {
        // A list of Permit need not be in the order of creation, so this one never is.
        Deque<JsonObject> newestFirst = new ArrayDeque<>();
        all.forEach(newestFirst::addFirst);
        JsonArray found = matching(call.query(), newestFirst);
        int size = pageSize(call.query());
        JsonArray items = onPage(call.query(), found);
        JsonObject schema = replySchema(call.operation().spec());
        boolean plain = schema.has("items") || schema.has("anyOf");
        boolean counted =
                call.query().getOrDefault("include_total_count", List.of()).contains("true");
        if (plain && !counted) return items;
        JsonObject counts = new JsonObject();
        counts.add("data", items);
        counts.addProperty("total_count", found.size());
        counts.addProperty("page_count", (found.size() + size - 1) / size);
        return counts;
    }

    static JsonArray matching(Map<String, List<String>> query, Iterable<JsonObject> all) {
        JsonArray found = new JsonArray();
        for (JsonObject item : all) if (matches(query, item)) found.add(item);
        return found;
    }

    private static boolean matches(Map<String, List<String>> query, JsonObject item) {
        for (Map.Entry<String, List<String>> filter : query.entrySet()) {
            List<String> wanted = filter.getValue();
            if (filter.getKey().startsWith(ATTRIBUTE)) {
                String name = filter.getKey().substring(ATTRIBUTE.length());
                if (!hasAttribute(item, name, wanted.get(0))) return false;
                continue;
            }
            boolean kept =
                    switch (filter.getKey()) {
                        case "page", "per_page", "include_total_count", "include_built_in" -> true;
                        case "role" ->
                                item.has("associated_tenants")
                                        ? item.get("associated_tenants")
                                                .toString()
                                                .contains('"' + wanted.get(0) + '"')
                                        : wanted.contains(text(item, "role"));
                        case "search" ->
                                wanted.stream().anyMatch(part -> item.toString().contains(part));
                        case "permission" ->
                                wanted.stream()
                                        .anyMatch(action ->
                                                text(item, "permission").endsWith(":" + action));
                        case "resource" -> {
                            boolean typed = item.has("resource");
                            String type = typed ? text(item, "resource") : "";
                            String on = text(item, "resource_instance");
                            yield wanted.contains(type) || on.startsWith(wanted.get(0) + ":");
                        }
                        case "object_type", "subject_type" -> {
                            String field = filter.getKey().replace("_type", "");
                            yield text(item, field).startsWith(wanted.get(0) + ":");
                        }
                        default -> {
                            String name = FIELDS.getOrDefault(filter.getKey(), filter.getKey());
                            JsonObject holder =
                                    !item.has(name) && item.has("access_request_details")
                                            ? item.getAsJsonObject("access_request_details")
                                            : item;
                            if (!holder.has(name)) name = "group_" + name;
                            yield holder.has(name) && wanted.contains(text(holder, name));
                        }
                    };
            if (!kept) return false;
        }
        return true;
    }

    /** Compares the text of a value, as the database does. */
    private static boolean hasAttribute(JsonObject item, String name, String wanted) {
        JsonElement attributes =
                item.get(item.has("type_attributes") ? "type_attributes" : "attributes");
        if (attributes == null || !attributes.isJsonObject()) return false;
        JsonElement value = attributes.getAsJsonObject().get(name);
        if (value == null || value.isJsonNull()) return false;
        if (!value.isJsonPrimitive()) return value.toString().equals(wanted);
        String text = value.getAsString();
        boolean number = value.getAsJsonPrimitive().isNumber();
        return wanted.equals(number ? new BigDecimal(text).toPlainString() : text);
    }

    // Schema

    private static JsonObject scope(String apiKey) {
        if (apiKey.equals(API_KEY)) {
            return object(
                    "organization_id",
                    ORGANIZATION,
                    "project_id",
                    PROJECT,
                    "environment_id",
                    ENVIRONMENT);
        }
        if (!apiKey.equals(PROJECT_API_KEY)) throw new Refusal(401, "unknown API key");
        return object("organization_id", ORGANIZATION, "project_id", PROJECT);
    }

    private JsonObject owner(Call call) {
        return get(call.parent());
    }

    private static JsonObject grants(JsonObject role) {
        if (!role.has("granted_to")) role.add("granted_to", new JsonObject());
        return role.getAsJsonObject("granted_to");
    }

    private JsonArray extended(Call call, boolean ancestors) {
        JsonObject role = owner(call);
        String collection = call.parent().substring(0, call.parent().lastIndexOf('/'));
        return select(
                items(collection),
                other -> {
                    JsonObject from = ancestors ? role : other;
                    JsonObject to = ancestors ? other : role;
                    return from.has("extends") && list(from, "extends").contains(to.get("key"));
                });
    }

    private JsonArray parents(Call call, boolean ancestors) {
        JsonObject set = owner(call);
        return select(
                items(SCHEMA + "condition_sets"),
                other -> {
                    JsonObject child = ancestors ? set : other;
                    JsonObject parent = ancestors ? other : set;
                    return child.has("parent_id")
                            && List.of(text(parent, "id"), text(parent, "key"))
                                    .contains(text(child, "parent_id"));
                });
    }

    /**
     * Refuses a set without conditions, and a resource set that tests an attribute which its
     * resource does not have.
     */
    private void checkConditions(JsonObject conditionSet) {
        List<String> names = namesIn(conditionSet.get("conditions"));
        if (names.isEmpty()) throw new Refusal(400, "a set needs conditions");
        String resource = text(conditionSet, "resource_id");
        if (resource.isEmpty()) return;
        String key = find(SCHEMA + "resources", resource).getKey();
        var attributes = items(SCHEMA + "resources/" + key + "/attributes").keySet();
        for (String name : names) {
            if (name.startsWith("resource.")
                    && !attributes.contains(name.substring("resource.".length()))) {
                throw new Refusal(400, key + " has no attribute for " + name);
            }
        }
    }

    private static List<String> namesIn(JsonElement json) {
        List<String> names = new ArrayList<>();
        if (json instanceof JsonArray array) {
            array.forEach(item -> names.addAll(namesIn(item)));
        } else if (json instanceof JsonObject object) {
            names.addAll(object.keySet());
            object.asMap().values().forEach(value -> names.addAll(namesIn(value)));
        }
        return names;
    }

    private static JsonArray select(Map<String, JsonObject> items, Predicate<JsonObject> kept) {
        JsonArray selected = new JsonArray();
        items.values().stream().filter(kept).forEach(selected::add);
        return selected;
    }

    private JsonObject replaceRoles(JsonObject body) {
        JsonObject result = new JsonObject();
        JsonArray created = list(result, "created");
        JsonArray updated = list(result, "updated");
        for (JsonElement element : list(body, "operations")) {
            JsonObject role = element.getAsJsonObject();
            String key = text(role, "key");
            JsonObject old = schema("roles").remove(key);
            (old == null ? created : updated).add(key);
            add(SCHEMA + "roles", key, role);
        }
        return result;
    }

    private static String ruleKey(JsonObject rule) {
        return text(rule, "user_set")
                + "|"
                + text(rule, "permission")
                + "|"
                + text(rule, "resource_set");
    }

    // Groups

    private JsonElement group(Call call) {
        String groups = SCHEMA + "groups";
        if (call.operation().id().equals("create_group")) {
            return add(groups, text(call.body(), "group_instance_key"), call.body());
        }
        if (call.operation().id().equals("list_direct_group")) {
            return page(call, items(groups).values());
        }
        String key = call.keys().get("group_instance_key");
        JsonObject group = find(groups, key).getValue();
        JsonElement user = new JsonPrimitive(call.keys().getOrDefault("user_id", ""));
        switch (call.operation().id()) {
            case "get_direct_group" -> {
                return group;
            }
            case "delete_group" -> {
                return remove(groups, key);
            }
            case "assign_user_to_group" -> list(group, "users").add(user);
            case "remove_user_from_group" -> list(group, "users").remove(user);
            case "assign_group_to_group" ->
                    list(group, "children").add(call.body().get("group_instance_key"));
            case "remove_group_from_group" ->
                    list(group, "children").remove(call.body().get("group_instance_key"));
            case "assign_role_to_group" -> list(group, "roles").add(call.body());
            case "remove_role_from_group" -> list(group, "roles").remove(call.body());
            case "list_group_users" -> {
                return page(call, named(list(group, "users")));
            }
            case "list_group_roles" -> {
                List<JsonObject> roles = new ArrayList<>();
                for (JsonElement granted : list(group, "roles")) {
                    JsonObject role = granted.getAsJsonObject().deepCopy();
                    role.add("key", role.get("role"));
                    roles.add(role);
                }
                return page(call, roles);
            }
            case "list_group_children" -> {
                List<JsonObject> children = new ArrayList<>();
                for (JsonElement child : list(group, "children")) {
                    children.add(find(groups, child.getAsString()).getValue());
                }
                return page(call, children);
            }
            case "list_group_parents" -> {
                List<JsonObject> parents = new ArrayList<>();
                for (JsonObject other : items(groups).values()) {
                    if (list(other, "children").contains(new JsonPrimitive(key)))
                        parents.add(other);
                }
                return page(call, parents);
            }
            default -> throw new Refusal(501, "no " + call.operation().id());
        }
        return group;
    }

    private static List<JsonObject> named(JsonArray keys) {
        List<JsonObject> objects = new ArrayList<>();
        for (JsonElement key : keys) objects.add(object("key", key.getAsString()));
        return objects;
    }

    // Facts

    private JsonObject createInstance(JsonObject instance) {
        find(FACTS + "tenants", text(instance, "tenant"));
        find(SCHEMA + "resources", text(instance, "resource"));
        return add(FACTS + "resource_instances", instanceKey(instance), instance);
    }

    private static String instanceKey(JsonObject instance) {
        return text(instance, "resource") + ":" + text(instance, "key");
    }

    private JsonObject createTuple(JsonObject body) {
        JsonObject tuple = body.deepCopy();
        JsonObject object = find(FACTS + "resource_instances", text(body, "object")).getValue();
        find(FACTS + "resource_instances", text(body, "subject"));
        tuple.add("tenant", object.get("tenant"));
        return add(FACTS + "relationship_tuples", tupleKey(body), tuple);
    }

    private JsonElement removeTuple(JsonObject body) {
        return remove(FACTS + "relationship_tuples", tupleKey(body));
    }

    private static String tupleKey(JsonObject tuple) {
        return text(tuple, "subject") + "|" + text(tuple, "relation") + "|" + text(tuple, "object");
    }

    // Environments and PDPs

    private JsonObject copy(Call call) {
        get(ENVIRONMENTS + "/" + call.keys().get("env_id"));
        JsonObject target = call.body().getAsJsonObject("target_env").getAsJsonObject("new");
        return add(ENVIRONMENTS, text(target, "key"), target);
    }

    private JsonObject refresh(Call call) {
        JsonArray ids = new JsonArray();
        String pdp = call.keys().get("pdp_id");
        if (pdp != null) ids.add(text(find(PDPS + "configs", pdp).getValue(), "id"));
        if (pdp == null) {
            items(PDPS + "configs").values().forEach(config -> ids.add(config.get("id")));
        }
        JsonObject reply = object("update_id", SpecSchemas.newId());
        reply.add("pdp_ids", ids);
        return reply;
    }

    // Access requests and operation approvals

    private static JsonObject login(JsonObject body) {
        String token = "session~" + text(body, "user_id") + "~" + text(body, "tenant_id");
        return object("redirect_url", "https://example.com", "element_bearer_token", token);
    }

    private JsonElement request(Call call) {
        String id = call.operation().id();
        boolean approval = id.contains("operation_approval");
        String[] session = call.apiKey().split("~");
        String userKey = session.length > 1 ? session[1] : call.keys().get("user_id");
        String user = text(find(FACTS + "users", userKey).getValue(), "id");
        String tenant = call.keys().get("tenant_id");
        if (tenant != null && !new StandInUsers(this).isMember(userKey, tenant)) {
            throw new Refusal(401, userKey + " is not in " + tenant);
        }
        JsonObject config = find(CONFIGS, call.keys().get("elements_config_id")).getValue();
        String requests = "requests of " + text(config, "id");
        if (id.startsWith("create_")) {
            JsonObject created = call.body().deepCopy();
            JsonObject details = created.getAsJsonObject("access_request_details");
            created.addProperty("status", "pending");
            created.addProperty("type", approval ? "operation_approval" : "access_request");
            created.addProperty("requesting_user_id", user);
            created.add("resource_key", details.get("resource"));
            created.add("resource_instance_key", details.get("resource_instance"));
            return add(requests, SpecSchemas.newId(), created);
        }
        if (id.startsWith("list_")) {
            List<JsonObject> visible = new ArrayList<>();
            for (JsonObject item : items(requests).values()) {
                if (isOf(user, item) || mayReview(userKey, config, item)) visible.add(item);
            }
            return page(call, visible);
        }
        String key = call.keys().get(approval ? "operation_approval_id" : "access_request_id");
        JsonObject item = find(requests, key).getValue();
        boolean reviewer = mayReview(userKey, config, item);
        if (id.startsWith("get_")) {
            if (!reviewer && !isOf(user, item)) throw new Refusal(403, "not yours");
            return item;
        }
        if (id.startsWith("cancel_")) {
            if (!isOf(user, item)) throw new Refusal(403, "not yours");
            item.addProperty("status", "canceled");
            return item;
        }
        if (!reviewer || isOf(user, item)) throw new Refusal(403, "not a reviewer of this");
        if (call.body().has("reviewer_comment")) {
            item.add("reviewer_comment", call.body().get("reviewer_comment"));
        }
        item.addProperty("reviewer_user_id", user);
        if (id.startsWith("deny_")) item.addProperty("status", "denied");
        if (id.startsWith("update_") && call.body().has("role")) {
            item.getAsJsonObject("access_request_details").add("role", call.body().get("role"));
        }
        if (id.startsWith("approve_")) {
            item.addProperty("status", "approved");
            grant(item);
        }
        return item;
    }

    private static boolean isOf(String user, JsonObject request) {
        return text(request, "requesting_user_id").equals(user);
    }

    private boolean mayReview(String user, JsonObject config, JsonObject request) {
        JsonObject details = request.getAsJsonObject("access_request_details");
        JsonObject levels = config.getAsJsonObject("roles_to_levels");
        for (JsonObject assignment : facts("role_assignments").values()) {
            if (!text(assignment, "user").equals(user)) continue;
            if (text(request, "type").equals("operation_approval")) {
                if (text(assignment, "role").equals("_Reviewer_")
                        && text(assignment, "resource_instance").equals(instanceOf(details))) {
                    return true;
                }
            } else if (text(assignment, "tenant").equals(text(details, "tenant"))
                    && list(levels, "LEVEL_1").contains(assignment.get("role"))
                    && hasLevel(levels, details.get("role"))) {
                return true;
            }
        }
        return false;
    }

    /** A request for a role without a level, or with a hidden one, has no reviewer. */
    private static boolean hasLevel(JsonObject levels, JsonElement role) {
        return Stream.of("LEVEL_1", "LEVEL_2", "LEVEL_3", "LEVEL_4")
                .anyMatch(level -> list(levels, level).contains(role));
    }

    private void grant(JsonObject request) {
        JsonObject details = request.getAsJsonObject("access_request_details");
        String user = "";
        for (Map.Entry<String, JsonObject> known : facts("users").entrySet()) {
            if (isOf(text(known.getValue(), "id"), request)) user = known.getKey();
        }
        boolean approval = text(request, "type").equals("operation_approval");
        JsonObject assignment =
                object(
                        "user",
                        user,
                        "role",
                        approval ? "_Approved_" : text(details, "role"),
                        "tenant",
                        text(details, "tenant"));
        if (approval) assignment.addProperty("resource_instance", instanceOf(details));
        new StandInUsers(this).assign(assignment);
    }

    private static String instanceOf(JsonObject details) {
        return text(details, "resource") + ":" + text(details, "resource_instance");
    }

    // JSON

    static String text(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }

    /** Returns the list under the name, which it adds if there is none. */
    static JsonArray list(JsonObject object, String name) {
        JsonElement value = object.get(name);
        if (value == null || value.isJsonNull()) object.add(name, new JsonArray());
        return object.getAsJsonArray(name);
    }

    static JsonObject object(Object... namesAndValues) {
        JsonObject object = new JsonObject();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            Object value = namesAndValues[i + 1];
            object.add(
                    (String) namesAndValues[i],
                    value == null
                            ? JsonNull.INSTANCE
                            : value instanceof JsonElement json
                                    ? json
                                    : new JsonPrimitive((String) value));
        }
        return object;
    }

    private static Map<String, List<String>> query(String text) {
        Map<String, List<String>> query = new HashMap<>();
        for (String pair : text.split("&")) {
            if (pair.isEmpty()) continue;
            String[] parts = pair.split("=", 2);
            query.computeIfAbsent(decode(parts[0]), name -> new ArrayList<>())
                    .add(decode(parts[1]));
        }
        return query;
    }

    private static String decode(String text) {
        return URLDecoder.decode(text, StandardCharsets.UTF_8);
    }
}
