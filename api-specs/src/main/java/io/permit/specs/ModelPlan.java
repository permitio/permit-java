package io.permit.specs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Decides which classes to generate from the corrected spec, and what is in each.
 *
 * <p>It follows only the fields that the models show, from the operations that the SDK targets.
 */
final class ModelPlan {
    private static final String JSON = "application/json";
    private static final Map<String, String> ACRONYMS =
            Map.of(
                    "id", "ID", "url", "URL", "api", "API", "pdp", "PDP", "jwks", "JWKS", "ttl",
                    "TTL", "ip", "IP", "urn", "URN");

    /** Texts in a list or a map, at any depth. */
    private static final Pattern TEXTS = Pattern.compile("((List<)|(Map<String, ))+String>+");

    private final JsonObject schemas;
    private final ModelRules rules;
    private final Set<String> cleared;

    /** Where a schema is used. */
    private static final class Use {
        private boolean request;
        private boolean reply;
        private boolean released;
        private final Set<String> queries = new TreeSet<>();
        private final Set<String> sends = new TreeSet<>();
        private final Set<String> returns = new TreeSet<>();
        private final Set<String> parents = new TreeSet<>();
    }

    private final Map<String, Use> uses = new TreeMap<>();
    private final Map<String, Model> inlineEnums = new TreeMap<>();
    private final Set<String> requestRoots = new TreeSet<>();
    private final Set<String> replyRoots = new TreeSet<>();
    private final List<Model> models = new ArrayList<>();
    private final List<ListBody> listBodies = new ArrayList<>();

    /**
     * A request body with a single list, which gets an encoder and no class.
     *
     * @param schema the name of the schema
     * @param json the name of the list in JSON
     * @param type the type of the list
     * @param classes the classes that the list holds
     */
    record ListBody(String schema, String json, JavaType type, Set<String> classes) {}

    private ModelPlan(JsonObject spec, ModelRules rules, Set<String> cleared) {
        this.schemas = Schemas.all(spec);
        this.rules = rules;
        this.cleared = cleared;
    }

    /**
     * Plans the classes. Read them only if the rules then have no problem.
     *
     * @param spec the corrected spec of the API
     * @param registry operations.json
     * @param behaviour behaviour.json, which says what null does
     * @param rules models.json
     */
    static ModelPlan of(
            JsonObject spec, JsonObject registry, JsonObject behaviour, ModelRules rules) {
        JsonObject shared = SharedClasses.apply(spec, registry, rules);
        Set<String> cleared = new HashSet<>();
        for (JsonElement row : behaviour.getAsJsonArray("nulls")) {
            if (Json.text(row.getAsJsonObject(), "null").equals("clears")) {
                cleared.add(Json.text(row.getAsJsonObject(), "field"));
            }
        }
        ModelPlan plan = new ModelPlan(shared, rules, cleared);
        plan.findUses(shared, registry);
        for (Map.Entry<String, Use> use : plan.uses.entrySet()) {
            JsonObject rule = rules.model(use.getKey());
            if (rule != null) plan.add(use.getKey(), rule, use.getValue());
        }
        plan.models.addAll(plan.inlineEnums.values());
        return plan;
    }

    List<Model> models() {
        return models;
    }

    /** Returns the classes that a request body is, or is a list of. */
    Set<String> requestRoots() {
        return classes(requestRoots);
    }

    /** Returns the classes that a reply is, or is a list or a page of. */
    Set<String> replyRoots() {
        return classes(replyRoots);
    }

    /** Returns the request bodies that have an encoder and no class. */
    List<ListBody> listBodies() {
        return listBodies;
    }

    private Set<String> classes(Set<String> names) {
        Set<String> classes = new TreeSet<>();
        for (String name : names) {
            JsonObject rule = rules.model(name);
            if (rule != null && rule.has("class")) classes.add(Json.text(rule, "class"));
        }
        return classes;
    }

    private void findUses(JsonObject spec, JsonObject registry) {
        Map<String, JsonObject> rows = OperationRegistry.rowsByRoute(registry);
        Set<String> targeted = OperationRegistry.targetedRoutes(registry, OperationRegistry.API);
        for (Operation operation : Operation.of(spec)) {
            if (!targeted.contains(operation.route())) continue;
            boolean released = !operation.stage().equals("early-access");
            String method = javaMethod(rows.get(operation.route()));
            JsonObject definition = operation.definition();
            for (String root : queryRoots(definition)) {
                visit(root, true, released, new HashSet<>());
                if (method != null) uses.get(root).queries.add(method);
            }
            for (String root : roots(definition.get("requestBody"))) {
                requestRoots.add(root);
                visit(root, true, released, new HashSet<>());
                if (method == null) continue;
                uses.get(root).sends.add(method);
                JsonObject rule = rules.model(root);
                if (rule == null || !"list".equals(Json.text(rule, "as"))) continue;
                for (String item : Schemas.references(shown(root))) {
                    uses.get(item).sends.add(method);
                }
            }
            for (Map.Entry<String, JsonElement> reply :
                    definition.getAsJsonObject("responses").entrySet()) {
                if (!reply.getKey().startsWith("2")) continue;
                for (String root : roots(reply.getValue())) {
                    replyRoots.add(root);
                    visit(root, false, released, new HashSet<>());
                    if (method == null) continue;
                    uses.get(root).returns.add(method);
                    JsonObject rule = rules.model(root);
                    if (rule == null || !"client".equals(Json.text(rule, "as"))) continue;
                    for (String item : Schemas.references(shown(root))) {
                        if (uses.containsKey(item)) uses.get(item).returns.add(method);
                    }
                }
            }
        }
    }

    /** Returns the call of the SDK for an operation, or null if it has none. */
    static String javaMethod(JsonObject row) {
        String service = Json.text(row, "service");
        if (service == null) return null;
        String owner = service.equals("permit") ? "permit" : "permit." + service + "()";
        return owner + "." + Json.text(row, "method") + "(...)";
    }

    /** Returns the schemas that the query parameters of an operation are, or are a list of. */
    private static Set<String> queryRoots(JsonObject definition) {
        Set<String> found = new TreeSet<>();
        if (!definition.has("parameters")) return found;
        for (JsonElement element : definition.getAsJsonArray("parameters")) {
            JsonObject parameter = element.getAsJsonObject();
            if ("query".equals(Json.text(parameter, "in"))) {
                found.addAll(Schemas.references(parameter.get("schema")));
            }
        }
        return found;
    }

    /** Returns the schemas that a body is, or is a list or a page of. */
    private Set<String> roots(JsonElement body) {
        Set<String> found = new TreeSet<>();
        if (body == null) return found;
        JsonObject content = body.getAsJsonObject().getAsJsonObject("content");
        if (content == null || !content.has(JSON)) return found;
        for (String name :
                Schemas.references(content.getAsJsonObject(JSON).getAsJsonObject("schema"))) {
            JsonObject rule = rules.model(name);
            if (rule != null && "page".equals(Json.text(rule, "as"))) {
                found.addAll(Schemas.references(pageItems(name)));
            } else {
                found.add(name);
            }
        }
        return found;
    }

    private JsonElement pageItems(String name) {
        Map<String, String> forms = shownForms(name);
        String items = forms.remove("data");
        // Only some pages have it. It repeats the total, up to a limit.
        forms.remove("pagination_count", "integer");
        if (items == null
                || !items.startsWith("[")
                || !forms.equals(Map.of("page_count", "integer", "total_count", "integer"))) {
            rules.problem(
                    name
                            + " is not a list with its counts any more: "
                            + shownForms(name)
                            + ". Change the client's reader of pages, then the generator.");
            return new JsonObject();
        }
        return schemas.getAsJsonObject(name).getAsJsonObject("properties").get("data");
    }

    private Map<String, String> shownForms(String schema) {
        Map<String, String> forms = new TreeMap<>();
        shown(schema)
                .asMap()
                .forEach((field, form) -> forms.put(field, Schemas.form(form.getAsJsonObject())));
        return forms;
    }

    private void visit(String name, boolean request, boolean released, Set<String> seen) {
        if (!seen.add(name)) return;
        Use use = uses.computeIfAbsent(name, key -> new Use());
        use.request |= request;
        use.reply |= !request;
        use.released |= released;
        for (Map.Entry<String, JsonElement> property : shown(name).entrySet()) {
            if ("object".equals(rules.kind(name + "." + property.getKey()))) continue;
            for (String child : Schemas.references(property.getValue())) {
                JsonObject rule = rules.model(child);
                Set<String> next = Set.of(child);
                if (rule != null && "page".equals(Json.text(rule, "as"))) {
                    next = Schemas.references(pageItems(child));
                }
                for (String item : next) {
                    visit(item, request, released, seen);
                    uses.get(item).parents.add(name);
                }
            }
        }
    }

    /** Returns the fields that the API documents and models.json does not leave out. */
    private JsonObject shown(String name) {
        JsonObject shown = Schemas.shownProperties(schemas.getAsJsonObject(name));
        shown.keySet().removeIf(field -> "omitted".equals(rules.kind(name + "." + field)));
        return shown;
    }

    private void add(String schema, JsonObject rule, Use use) {
        JsonObject definition = schemas.getAsJsonObject(schema);
        String as = Json.text(rule, "as");
        if (!definition.has("enum") && !hasFixedFields(definition)) {
            rules.problem(schema + " is not an object with fixed fields: " + definition);
            return;
        }
        if (as != null) {
            if (as.equals("empty") && !Schemas.shownProperties(definition).keySet().isEmpty()) {
                rules.problem(schema + " has fields now. Give it a class in models.json.");
            }
            if (as.equals("omitted")
                    && (requestRoots.contains(schema) || replyRoots.contains(schema))) {
                rules.problem(schema + " is omitted, and a request or a reply holds it.");
            }
            if (as.equals("list")) addListBody(schema, definition, use);
            if (as.equals("client")) checkClientFields(schema, rule);
            return;
        }
        String name = Json.text(rule, "class");
        if (definition.has("enum")) {
            models.add(enumeration(name, definition, words(use), !use.released));
            return;
        }
        List<Model.Field> fields = new ArrayList<>();
        Set<String> required = new HashSet<>();
        if (definition.has("required")) {
            definition.getAsJsonArray("required").forEach(item -> required.add(item.getAsString()));
        }
        for (Map.Entry<String, JsonElement> property : shown(schema).entrySet()) {
            fields.add(
                    field(
                            schema,
                            property.getKey(),
                            property.getValue().getAsJsonObject(),
                            required.contains(property.getKey()),
                            use));
        }
        if (use.request) {
            Set<String> missing = new TreeSet<>(required);
            missing.removeAll(shown(schema).keySet());
            if (!missing.isEmpty()) {
                rules.problem(schema + " requires " + missing + ", which the model does not have.");
            }
        }
        List<String> words = new ArrayList<>(List.of(words(use)));
        words.addAll(JavaText.paragraphs(rules.note(schema)));
        models.add(
                new Model(
                        name,
                        String.join(" ", words),
                        !use.released,
                        null,
                        use.request,
                        use.reply,
                        fields,
                        builderParameters(schema, rule, fields, use.request)));
    }

    private static boolean hasFixedFields(JsonObject definition) {
        JsonElement others = definition.get("additionalProperties");
        return "object".equals(Json.text(definition, "type"))
                && (others == null || others.equals(new JsonPrimitive(false)))
                && !definition.has("patternProperties")
                && !definition.has("anyOf")
                && !definition.has("oneOf")
                && !definition.has("allOf");
    }

    private void addListBody(String schema, JsonObject definition, Use use) {
        JsonObject shown = shown(schema);
        String json = shown.keySet().stream().findFirst().orElse("");
        JsonObject list = shown.getAsJsonObject(json);
        if (shown.size() != 1
                || !"array".equals(Json.text(list, "type"))
                || !definition.has("required")
                || use.reply
                || !requestRoots.contains(schema)) {
            rules.problem(schema + " is not a request body with one list that it needs.");
            return;
        }
        String path = schema + "." + json;
        rules.checkSensitive(path, json, list);
        listBodies.add(
                new ListBody(
                        schema, json, type(path, json, list), classes(Schemas.references(list))));
    }

    /** The client writes or reads such a schema by hand, so it must hear of a change. */
    private void checkClientFields(String schema, JsonObject rule) {
        Map<String, String> expected = new TreeMap<>();
        rule.getAsJsonObject("fields")
                .asMap()
                .forEach((field, form) -> expected.put(field, form.getAsString()));
        Map<String, String> found = shownForms(schema);
        if (!found.equals(expected)) {
            rules.problem(
                    schema
                            + " has other fields now: "
                            + found
                            + ". Change the code of the client that handles it, then models.json.");
        }
    }

    private List<Model.Field> builderParameters(
            String schema, JsonObject rule, List<Model.Field> fields, boolean request) {
        List<Model.Field> parameters = new ArrayList<>();
        if (!request) return parameters;
        Set<String> expected = new TreeSet<>();
        for (Model.Field field : fields) {
            if (field.required() && !field.nullable()) expected.add(field.json());
        }
        List<String> listed = new ArrayList<>();
        if (rule.has("required")) {
            rule.getAsJsonArray("required").forEach(item -> listed.add(item.getAsString()));
        }
        if (listed.size() != expected.size() || !expected.equals(new TreeSet<>(listed))) {
            rules.problem(
                    "models.json: required of "
                            + schema
                            + " must list "
                            + expected
                            + ", in the order that its builder takes them.");
            return parameters;
        }
        for (String json : listed) {
            fields.stream().filter(field -> field.json().equals(json)).forEach(parameters::add);
        }
        return parameters;
    }

    private Model.Field field(
            String schema, String json, JsonObject definition, boolean required, Use use) {
        String path = schema + "." + json;
        if (!isBoolean(definition)) rules.checkSensitive(path, json, definition);
        rules.checkShown(path, definition);
        String kind = rules.kind(path);
        boolean any = Schemas.isAny(definition);
        JavaType type = any ? null : type(path, json, definition);
        if (any && use.request) rules.problem(path + " can be anything, also in a request.");
        if (use.request && type != null && type.name().contains("Instant")) {
            rules.problem(path + " is a time in a request, which the SDK does not write yet.");
        }
        boolean notBlank = rules.notBlank(path);
        if (notBlank && !(use.request && type != null && type.name().equals("String"))) {
            rules.problem(path + " is in notBlank of models.json, and is no text of a request.");
        }
        boolean redacted = isRedacted(path, json, definition);
        // Any other row of the field itself has decided about its content.
        if ((kind == null || kind.equals("object")) && (any || hasAnyContent(type))) {
            redacted |= rules.redactsAnyContent(path, json);
        }
        String description = Json.text(definition, "description");
        return new Model.Field(
                json,
                rules.javaName(path, json),
                words(rules.javaName(path, json)),
                type,
                rules.note(path) + "\n\n" + (description == null ? "" : rules.spell(description)),
                required,
                Schemas.isNullable(definition),
                use.request && cleared.contains(path),
                any || !use.reply ? null : fallback(path, definition, type),
                redacted ? Model.Print.REDACTED : Model.Print.VALUE,
                rules.onlySomeCallsReturn(schema, json),
                notBlank);
    }

    private boolean isRedacted(String path, String json, JsonObject definition) {
        return "redacted".equals(rules.kind(path))
                || (!isBoolean(definition) && rules.redactsPersonalData(path, json));
    }

    private static boolean hasAnyContent(JavaType type) {
        String name = type.name();
        return name.contains("Object>")
                || (TEXTS.matcher(name).matches() && !name.equals("List<String>"));
    }

    /** Returns the default of the spec as Java, or null when it has none. */
    private String fallback(String path, JsonObject definition, JavaType type) {
        JsonElement value = definition.get("default");
        if (value == null || value.isJsonNull()) return null;
        if (value.isJsonArray() && value.getAsJsonArray().isEmpty()) return "List.of()";
        if (value.isJsonObject()) {
            // An object with defaults of its own is left out: the accessor says so with null.
            return value.getAsJsonObject().isEmpty() && type.name().startsWith("Map<")
                    ? "Map.of()"
                    : null;
        }
        if (value.isJsonPrimitive()) {
            String text = value.getAsString();
            return switch (type.name()) {
                case "Boolean" -> text;
                case "Long" -> text + "L";
                case "String" -> JavaText.literal(text);
                default -> type.name() + ".of(" + JavaText.literal(text) + ")";
            };
        }
        rules.problem(path + " has a default that the generator does not know: " + value);
        return null;
    }

    private JavaType type(String path, String json, JsonObject definition) {
        String kind = rules.kind(path);
        if ("object".equals(kind)) {
            if (!forms(definition).stream().allMatch(ModelPlan::isObject)) {
                rules.problem(path + " is not an object any more: " + definition);
            }
            return JavaType.anyObject(rules.javaName(path, json));
        }
        if ("secret".equals(kind)) {
            String name = rules.fieldClass(path);
            if (name == null && !forms(definition).stream().allMatch(ModelPlan::isText)) {
                rules.problem(path + " is not a text any more: " + definition);
            }
            return JavaType.model(
                    name == null ? "Secret" : name, JavaType.text("a secret").sample());
        }
        List<JsonObject> forms = forms(definition);
        if ("enum".equals(kind)) {
            String name = rules.fieldClass(path);
            Model model =
                    enumeration(name, forms.get(0), "A value of {@code " + json + "}.", false);
            Model other = inlineEnums.put(name, model);
            if (other != null && !other.values().equals(model.values())) {
                rules.problem(path + " has other values than the rest of " + name + ".");
            }
            return enumType(name, forms.get(0));
        }
        if (forms.size() == 1) return type(path, json, forms.get(0), kind);
        if (forms.stream().allMatch(ModelPlan::isText)) {
            return JavaType.text("text");
        }
        if (forms.size() == 2) {
            JsonObject list = form(forms, "array");
            if (form(forms, "string") != null
                    && list != null
                    && isText(list.getAsJsonObject("items"))) {
                return JavaType.text("text").list("JsonInput::strings");
            }
        }
        rules.problem(path + " has several forms. Choose one in models.json: " + definition);
        return JavaType.text("");
    }

    private JavaType type(String path, String json, JsonObject form, String kind) {
        for (String name : form.has("$ref") ? Schemas.references(form) : Set.<String>of()) {
            JsonObject rule = rules.model(name);
            String className = rule == null ? null : Json.text(rule, "class");
            if (className == null) {
                rules.problem(path + " holds " + name + ", which has no class.");
                return JavaType.text("");
            }
            JsonObject definition = schemas.getAsJsonObject(name);
            return definition.has("enum")
                    ? enumType(className, definition)
                    : JavaType.model(className, () -> sample(name));
        }
        if (form.has("enum") && form.getAsJsonArray("enum").size() > 0 && kind == null) {
            rules.problem(path + " has its own list of values. Name its class in models.json.");
        }
        String type = Json.text(form, "type");
        if (type == null) {
            rules.problem(path + " has a form that the generator does not know: " + form);
            return JavaType.text("");
        }
        return switch (type) {
            case "string" ->
                    "date-time".equals(Json.text(form, "format"))
                            ? new JavaType(
                                    "Instant",
                                    "Instant",
                                    "Instant",
                                    "JsonInput::instant",
                                    null,
                                    null,
                                    JavaType.text("2026-12-22T18:33:40.123456Z").sample())
                            : JavaType.text("text");
            case "integer" -> JavaType.basic("Long", "long", "integer", "9007199254740993");
            case "boolean" -> JavaType.basic("Boolean", "boolean", "bool", "true");
            case "array" -> item(path, json, form.getAsJsonObject("items")).list();
            case "object" -> objectType(path, json, form);
            default -> {
                rules.problem(path + " has a type that the generator does not know: " + type);
                yield JavaType.text("");
            }
        };
    }

    /** Returns the type of the values in a list or a map, which cannot hold null. */
    private JavaType item(String path, String json, JsonObject definition) {
        if (Schemas.isNullable(definition)) {
            rules.problem(path + " holds values that can be null, which the SDK does not read.");
        }
        return type(path, json, definition);
    }

    private JavaType objectType(String path, String json, JsonObject form) {
        JsonElement values = form.get("additionalProperties");
        if (form.has("patternProperties")) {
            JsonObject patterns = form.getAsJsonObject("patternProperties");
            if (patterns.size() != 1 || (values != null && values.isJsonObject())) {
                rules.problem(path + " is a map with several kinds of keys: " + form);
            }
            for (JsonElement value : patterns.asMap().values()) values = value;
        }
        // A map with values of several types, or of any type, is an object with any content.
        if (values == null
                || !values.isJsonObject()
                || values.getAsJsonObject().isEmpty()
                || values.getAsJsonObject().has("anyOf")) {
            return JavaType.anyObject(rules.javaName(path, json));
        }
        return item(path, json, values.getAsJsonObject()).map();
    }

    private static JavaType enumType(String name, JsonObject definition) {
        String first = definition.getAsJsonArray("enum").get(0).getAsString();
        return JavaType.model(name, JavaType.text(first).sample());
    }

    /** Returns the forms that a value can have, without null and without repeats. */
    private static List<JsonObject> forms(JsonObject definition) {
        if (!definition.has("anyOf")) return List.of(definition);
        List<JsonObject> forms = new ArrayList<>();
        for (JsonElement form : definition.getAsJsonArray("anyOf")) {
            if (!"null".equals(Json.text(form.getAsJsonObject(), "type"))) {
                forms.add(form.getAsJsonObject());
            }
        }
        return forms;
    }

    private static boolean isBoolean(JsonObject definition) {
        return forms(definition).stream().allMatch(f -> "boolean".equals(Json.text(f, "type")));
    }

    private static boolean isText(JsonObject form) {
        return "string".equals(Json.text(form, "type"));
    }

    private static boolean isObject(JsonObject form) {
        return form.has("$ref") || "object".equals(Json.text(form, "type"));
    }

    private static JsonObject form(List<JsonObject> forms, String type) {
        for (JsonObject form : forms) {
            if (type.equals(Json.text(form, "type"))) return form;
        }
        return null;
    }

    private static Model enumeration(
            String name, JsonObject definition, String words, boolean earlyAccess) {
        List<String> values = new ArrayList<>();
        definition.getAsJsonArray("enum").forEach(value -> values.add(value.getAsString()));
        return new Model(name, words, earlyAccess, values, true, true, List.of(), List.of());
    }

    /** Returns a JSON object with every field of a schema, for the tests of the models. */
    JsonObject sample(String schema) {
        JsonObject sample = new JsonObject();
        for (Map.Entry<String, JsonElement> property : shown(schema).entrySet()) {
            String json = property.getKey();
            JsonObject definition = property.getValue().getAsJsonObject();
            String path = schema + "." + json;
            JavaType type =
                    Schemas.isAny(definition)
                            ? JavaType.anyObject(json)
                            : type(path, json, definition);
            JsonElement value = type.sample().get();
            if (isRedacted(path, json, definition)) {
                value = JsonParser.parseString(value.toString().replace("text", "a secret"));
            }
            sample.add(json, value);
        }
        return sample;
    }

    /** Returns the schema of each class with fields, by the name of the class. */
    Map<String, String> schemasByClass() {
        Map<String, String> found = new TreeMap<>();
        for (String schema : uses.keySet()) {
            String name = Json.text(rules.model(schema), "class");
            if (name != null && !schemas.getAsJsonObject(schema).has("enum")) {
                found.put(name, schema);
            }
        }
        return found;
    }

    /** Returns the words of a Java name, for a sentence. */
    private static String words(String javaName) {
        List<String> words = new ArrayList<>();
        for (String part : javaName.split("(?=[A-Z])")) {
            String word = part.toLowerCase(Locale.ROOT);
            words.add(ACRONYMS.getOrDefault(word, word));
        }
        return String.join(" ", words);
    }

    private String words(Use use) {
        List<String> sentences = new ArrayList<>();
        if (!use.sends.isEmpty()) sentences.add("Sent by " + code(use.sends) + ".");
        if (!use.returns.isEmpty()) sentences.add("Returned by " + code(use.returns) + ".");
        if (sentences.isEmpty() && use.parents.isEmpty()) {
            sentences.add("Sent by " + code(use.queries) + ".");
        } else if (sentences.isEmpty()) {
            List<String> links = new ArrayList<>();
            for (String parent : classes(use.parents)) links.add("{@link " + parent + "}");
            sentences.add("A part of " + some(links) + ".");
        }
        return String.join(" ", sentences);
    }

    private static String code(Set<String> methods) {
        return some(methods.stream().map(method -> "{@code " + method + "}").toList());
    }

    /** Names up to three items, and says how many more there are. */
    private static String some(List<String> items) {
        if (items.size() > 3) {
            return String.join(", ", items.subList(0, 3)) + " and " + (items.size() - 3) + " more";
        }
        if (items.size() < 2) return String.join("", items);
        int last = items.size() - 1;
        return String.join(", ", items.subList(0, last)) + " or " + items.get(last);
    }
}
