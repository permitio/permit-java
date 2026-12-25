package io.permit.client.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import io.permit.client.internal.json.JsonFormatException;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Reads and writes each generated class with the JSON of samples.json. */
class GeneratedModelsTest {
    private static final Map<String, Sample> SAMPLES = load();
    private static final Set<String> PRINTED = Set.of("conditions", "type_attributes");

    /** One line of samples.json. */
    private record Sample(JsonObject row) {
        String name() {
            return row.get("class").getAsString();
        }

        JsonObject json() {
            return row.getAsJsonObject("json").deepCopy();
        }

        List<String> list(String key) {
            return row.getAsJsonArray(key).asList().stream().map(JsonElement::getAsString).toList();
        }

        String javaName(String field) {
            return row.getAsJsonObject("names").get(field).getAsString();
        }

        @Override
        public String toString() {
            return name();
        }
    }

    private static Map<String, Sample> load() {
        Map<String, Sample> samples = new TreeMap<>();
        try (InputStream file = GeneratedModelsTest.class.getResourceAsStream("samples.json")) {
            JsonParser.parseReader(new InputStreamReader(file, StandardCharsets.UTF_8))
                    .getAsJsonArray()
                    .forEach(row -> {
                        Sample sample = new Sample(row.getAsJsonObject());
                        samples.put(sample.name(), sample);
                    });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return samples;
    }

    static Stream<Sample> replies() {
        return SAMPLES.values().stream().filter(s -> s.row().get("reply").getAsBoolean());
    }

    static Stream<Sample> requests() {
        return SAMPLES.values().stream().filter(s -> s.row().get("request").getAsBoolean());
    }

    @ParameterizedTest
    @MethodSource("replies")
    void readsEveryField(Sample sample) {
        assertEquals(sample.json(), toJson(read(sample, sample.json())));
    }

    @ParameterizedTest
    @MethodSource("replies")
    void failsOnAMissingRequiredField(Sample sample) {
        for (String field : sample.list("required")) {
            JsonObject json = sample.json();
            json.remove(field);
            var error = assertThrows(JsonFormatException.class, () -> read(sample, json));
            assertEquals(sample.name() + "." + field + " is missing", error.getMessage());
        }
    }

    @ParameterizedTest
    @MethodSource("replies")
    void readsAReplyWithoutTheOptionalFields(Sample sample) {
        JsonObject missing = new JsonObject();
        JsonObject empty = new JsonObject();
        for (String field : sample.json().keySet()) {
            boolean required = sample.list("required").contains(field);
            missing.add(field, required ? sample.json().get(field) : null);
            if (!required) missing.remove(field);
            empty.add(field, required ? sample.json().get(field) : JsonNull.INSTANCE);
        }
        assertEquals(read(sample, missing), read(sample, empty));
    }

    @ParameterizedTest
    @MethodSource("replies")
    void ignoresAnUnknownField(Sample sample) {
        JsonObject json = sample.json();
        json.add("added_later", JsonParser.parseString("{\"a\": [1]}"));
        assertEquals(read(sample, sample.json()), read(sample, json));
        assertEquals(read(sample, sample.json()).hashCode(), read(sample, json).hashCode());
    }

    @ParameterizedTest
    @MethodSource("replies")
    void readsAnotherValueOfEachField(Sample sample) {
        Object model = read(sample, sample.json());
        for (String field : sample.json().keySet()) {
            JsonObject json = sample.json();
            json.add(field, another(json.get(field)));
            Object changed = read(sample, json);
            assertEquals(json, toJson(changed));
            assertNotEquals(model, changed, field);
        }
    }

    @ParameterizedTest
    @MethodSource("requests")
    void writesAnotherValueOfEachField(Sample sample) {
        Object model = build(sample, sample.json(), List.of());
        for (String field : sample.json().keySet()) {
            JsonObject json = sample.json();
            json.add(field, another(json.get(field)));
            Object changed = build(sample, json, List.of());
            assertEquals(json, write(sample, changed));
            assertNotEquals(model, changed, field);
        }
    }

    /** Returns another value of the same type. */
    private static JsonElement another(JsonElement value) {
        if (value.isJsonArray()) return new JsonArray();
        if (value instanceof JsonObject members) {
            JsonObject copy = members.deepCopy();
            String first = members.keySet().iterator().next();
            copy.add(first, another(members.get(first)));
            return copy;
        }
        JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) return new JsonPrimitive(!primitive.getAsBoolean());
        if (primitive.isNumber()) return new JsonPrimitive(primitive.getAsLong() + 1);
        String text = primitive.getAsString();
        return new JsonPrimitive(text.endsWith("Z") ? "2025-01-01T00:00:00Z" : text + "2");
    }

    @ParameterizedTest
    @MethodSource("replies")
    void aReplyThatIsNotAnObjectFails(Sample sample) {
        for (String text : List.of("null", "[]", "\"text\"", "{", "")) {
            assertThrows(
                    JsonFormatException.class,
                    () -> JsonInput.parse(text, in -> call(method(sample, "read"), null, in)));
        }
    }

    @ParameterizedTest
    @MethodSource("requests")
    void writesEveryField(Sample sample) {
        Object model = build(sample, sample.json(), List.of());
        assertEquals(sample.json(), write(sample, model));
        Object same = build(sample, sample.json(), List.of());
        assertEquals(model, same);
        assertEquals(model.hashCode(), same.hashCode());
    }

    @ParameterizedTest
    @MethodSource("requests")
    void leavesOutWhatIsNotSet(Sample sample) {
        JsonObject set = new JsonObject();
        List<String> clear = new ArrayList<>();
        for (String field : sample.list("required")) {
            if (sample.list("parameters").contains(field)) {
                set.add(field, sample.json().get(field));
            } else if (sample.list("clears").contains(field)) {
                clear.add(field);
            }
        }
        JsonObject written = write(sample, build(sample, set, clear));
        for (String field : written.keySet()) {
            boolean required = sample.list("required").contains(field);
            boolean fallback = sample.row().get("reply").getAsBoolean();
            assertTrue(required || fallback, field);
            if (required && !set.has(field)) assertTrue(written.get(field).isJsonNull(), field);
        }
        assertTrue(written.keySet().containsAll(sample.list("required")));
    }

    @ParameterizedTest
    @MethodSource("requests")
    void tellsNullFromAValueAndFromNothing(Sample sample) {
        Object full = build(sample, sample.json(), List.of());
        for (String field : sample.list("clears")) {
            // This one comes from the secret. ProxyConfigsServiceTest covers it.
            if (field.equals("auth_mechanism")) continue;
            Object cleared = build(sample, sample.json(), List.of(field));
            assertTrue(write(sample, cleared).get(field).isJsonNull(), field);
            assertNotEquals(full, cleared);
            JsonObject without = sample.json();
            without.remove(field);
            if (sample.list("required").contains(field)) {
                assertThrows(IllegalStateException.class, () -> build(sample, without, List.of()));
            } else {
                Object omitted = build(sample, without, List.of());
                assertFalse(write(sample, omitted).has(field), field);
                assertNotEquals(omitted, cleared);
            }
        }
    }

    @ParameterizedTest
    @MethodSource("requests")
    void rejectsANullValue(Sample sample) {
        for (Method method : builderClass(sample).getMethods()) {
            if (method.getDeclaringClass() == Object.class || method.getParameterCount() != 1) {
                continue;
            }
            if (method.getParameterTypes()[0].isPrimitive()) continue;
            Object builder = builder(sample, sample.json());
            assertThrows(
                    NullPointerException.class,
                    () -> call(method, builder, new Object[] {null}),
                    method::toString);
        }
    }

    @ParameterizedTest
    @MethodSource("replies")
    void aReplyDoesNotPrintACredential(Sample sample) {
        assertPrintsNoCredential(sample, read(sample, sample.json()));
    }

    @ParameterizedTest
    @MethodSource("requests")
    void aRequestDoesNotPrintACredential(Sample sample) {
        assertPrintsNoCredential(sample, build(sample, sample.json(), List.of()));
    }

    /** Each field that holds an object with any content, with its class. */
    static Stream<Arguments> freeFormFields() {
        JsonElement any = JsonParser.parseString("{\"n\": 9007199254740993, \"none\": null}");
        return SAMPLES.values().stream()
                .flatMap(sample ->
                        sample.json().entrySet().stream()
                                .filter(field -> field.getValue().equals(any))
                                .map(field -> Arguments.of(sample, field.getKey())));
    }

    @ParameterizedTest
    @MethodSource("freeFormFields")
    void printsOnlyTheFreeFormFieldsThatHoldNoCredential(Sample sample, String field) {
        JsonObject json = sample.json();
        json.add(field, JsonParser.parseString("{\"canary\": {\"list\": [\"canary\"]}}"));
        List<Object> models = new ArrayList<>();
        if (sample.row().get("reply").getAsBoolean()) models.add(read(sample, json));
        if (sample.row().get("request").getAsBoolean()) {
            models.add(build(sample, json, List.of()));
        }
        boolean printed = PRINTED.contains(field);
        for (Object model : models) {
            String text = model.toString();
            assertEquals(printed, text.contains("canary"), text);
            assertEquals(!printed, text.contains(sample.javaName(field) + "=[REDACTED]"), text);
        }
    }

    /** Each field of a request that holds an object with any content, or a list of them. */
    static Stream<Arguments> storedFields() {
        JsonElement any = JsonParser.parseString("{\"n\": 9007199254740993, \"none\": null}");
        JsonArray list = new JsonArray();
        list.add(any);
        return requests()
                .flatMap(sample ->
                        sample.json().entrySet().stream()
                                .filter(field -> Set.of(any, list).contains(field.getValue()))
                                .map(field -> Arguments.of(sample, field.getKey())));
    }

    @ParameterizedTest
    @MethodSource("storedFields")
    void refusesANumberOutsideTheRange(Sample sample, String field) {
        JsonObject json = sample.json();
        json.add(field, JsonParser.parseString("{\"n\": [18446744073709551615]}"));
        build(sample, json, List.of());
        json.add(field, JsonParser.parseString("{\"n\": [18446744073709551616]}"));
        var error =
                assertThrows(IllegalArgumentException.class, () -> build(sample, json, List.of()));
        assertTrue(
                error.getMessage().startsWith(sample.javaName(field) + " holds a number outside"),
                error.getMessage());
    }

    @Test
    void plantsAValueInEveryFieldThatIsRedacted() {
        Set<String> found = new TreeSet<>();
        freeFormFields().forEach(field -> found.add((String) field.get()[1]));
        found.removeAll(PRINTED);
        assertEquals(
                Set.of(
                        "additional_info",
                        "attributes",
                        "context",
                        "environment_object",
                        "input",
                        "organization_object",
                        "pdp_config_object",
                        "project_object",
                        "raw_data",
                        "result",
                        "settings"),
                found);
    }

    /** Each text field with the name of a person or a way to reach one, with its class. */
    static Stream<Arguments> personalFields() {
        Pattern name = Pattern.compile("mail$|phone|picture|avatar|(first|last|full|user)_name");
        return SAMPLES.values().stream()
                .flatMap(sample ->
                        sample.json().entrySet().stream()
                                .filter(field -> name.matcher(field.getKey()).find())
                                .filter(field -> field.getValue().isJsonPrimitive())
                                .filter(field -> field.getValue().getAsJsonPrimitive().isString())
                                .map(field -> Arguments.of(sample, field.getKey())));
    }

    @ParameterizedTest
    @MethodSource("personalFields")
    void printsNoPersonalData(Sample sample, String field) {
        JsonObject json = sample.json();
        json.addProperty(field, "canary@example.com");
        List<Object> models = new ArrayList<>();
        if (sample.row().get("reply").getAsBoolean()) models.add(read(sample, json));
        if (sample.row().get("request").getAsBoolean()) {
            models.add(build(sample, json, List.of()));
        }
        for (Object model : models) {
            String text = model.toString();
            assertFalse(text.contains("canary"), text);
            assertTrue(text.contains(sample.javaName(field) + "=[REDACTED]"), text);
        }
    }

    @Test
    void plantsAValueInEveryFieldWithPersonalData() {
        Set<String> found = new TreeSet<>();
        personalFields().forEach(field -> found.add((String) field.get()[1]));
        assertEquals(
                Set.of(
                        "email",
                        "first_name",
                        "last_name",
                        "requesting_user_email",
                        "requesting_user_first_name",
                        "requesting_user_last_name",
                        "user_email",
                        "user_name"),
                found);
    }

    private static void assertPrintsNoCredential(Sample sample, Object model) {
        assertTrue(model.toString().startsWith(sample.name() + "{"), model.toString());
        assertFalse(model.toString().contains("a secret"), model.toString());
    }

    private static Object read(Sample sample, JsonObject json) {
        return JsonInput.parse(json.toString(), in -> call(method(sample, "read"), null, in));
    }

    private static JsonObject write(Sample sample, Object model) {
        String text =
                JsonOutput.write(
                        model, (out, value) -> call(method(sample, "write"), null, out, value));
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static Method method(Sample sample, String name) {
        return Stream.of(type(sample.name()).getDeclaredMethods())
                .filter(method -> method.getName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static Class<?> type(String name) {
        try {
            return Class.forName("io.permit.client.model." + name);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    private static Class<?> builderClass(Sample sample) {
        return type(sample.name() + "$Builder");
    }

    private static Method named(Class<?> type, String name) {
        return Stream.of(type.getMethods())
                .filter(method -> method.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No method " + name + " in " + type));
    }

    private static Object call(Method method, Object target, Object... arguments) {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException cause) throw cause;
            throw new AssertionError(e.getCause());
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static Object builder(Sample sample, JsonObject json) {
        Method factory = named(type(sample.name()), "builder");
        List<Object> arguments = new ArrayList<>();
        Type[] types = factory.getGenericParameterTypes();
        for (String field : sample.list("parameters")) {
            arguments.add(value(types[arguments.size()], json.get(field)));
        }
        return call(factory, null, arguments.toArray());
    }

    /** Sets the fields that the JSON has, then clears some. */
    private static Object build(Sample sample, JsonObject json, List<String> clear) {
        Object builder = builder(sample, json);
        for (String field : json.keySet()) {
            if (sample.list("parameters").contains(field)) continue;
            Method setter = named(builderClass(sample), sample.javaName(field));
            Object value = value(setter.getGenericParameterTypes()[0], json.get(field));
            assertEquals(builder, call(setter, builder, value));
        }
        for (String field : clear) {
            String name = sample.javaName(field);
            String clearer = "clear" + Character.toUpperCase(name.charAt(0)) + name.substring(1);
            call(named(builderClass(sample), clearer), builder);
        }
        return call(named(builderClass(sample), "build"), builder);
    }

    /** Returns a Java value for a parameter, from its JSON. */
    private static Object value(Type type, JsonElement json) {
        if (type instanceof ParameterizedType generic) {
            Type[] arguments = generic.getActualTypeArguments();
            Type item = arguments[arguments.length - 1];
            if (generic.getRawType() == List.class) {
                List<JsonElement> items =
                        json.isJsonArray() ? json.getAsJsonArray().asList() : List.of(json);
                return items.stream().map(each -> value(item, each)).toList();
            }
            if (!(item instanceof Class<?> || item instanceof ParameterizedType)
                    || item == Object.class) {
                return JsonInput.parse(json.toString(), JsonInput::object);
            }
            Map<String, Object> members = new LinkedHashMap<>();
            json.getAsJsonObject()
                    .asMap()
                    .forEach((key, member) -> members.put(key, value(item, member)));
            return members;
        }
        if (type == String.class) return json.getAsString();
        if (type == long.class) return json.getAsLong();
        if (type == boolean.class) return json.getAsBoolean();
        if (type == ProxyConfigSecret.class) return ProxyConfigSecret.bearer(json.getAsString());
        Class<?> model = (Class<?>) type;
        if (json.isJsonObject()) {
            return build(SAMPLES.get(model.getSimpleName()), json.getAsJsonObject(), List.of());
        }
        return call(named(model, "of"), null, json.getAsString());
    }

    /** Returns the JSON of what the accessors of a model return. */
    private static JsonElement toJson(Object value) {
        if (value == null) return JsonNull.INSTANCE;
        if (value instanceof String text) return new JsonPrimitive(text);
        if (value instanceof Number number) return new JsonPrimitive(number);
        if (value instanceof Boolean bool) return new JsonPrimitive(bool);
        if (value instanceof Instant time) return new JsonPrimitive(time.toString());
        if (value instanceof Secret secret) return new JsonPrimitive(secret.reveal());
        if (value instanceof ProxyConfigSecret secret) return toJson(secret.revealText());
        if (value instanceof List<?> items) {
            JsonArray array = new JsonArray();
            items.forEach(item -> array.add(toJson(item)));
            return array;
        }
        JsonObject object = new JsonObject();
        if (value instanceof Map<?, ?> members) {
            members.forEach((key, member) -> object.add((String) key, toJson(member)));
            return object;
        }
        Sample sample = SAMPLES.get(value.getClass().getSimpleName());
        if (sample == null) return toJson(call(named(value.getClass(), "value"), value));
        for (String field : sample.json().keySet()) {
            object.add(field, toJson(call(named(value.getClass(), sample.javaName(field)), value)));
        }
        return object;
    }
}
