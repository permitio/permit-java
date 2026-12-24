package io.permit.specs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Set;

class BehaviourTest {
    private static final String NULLABLE =
            "{\"anyOf\":[{\"type\":\"string\"},{\"type\":\"null\"}]}";

    private final JsonObject spec =
            Json.parse(
                    """
                    {"paths": {
                      "/v2/a": {"patch": {"operationId": "a", "requestBody": {"$ref": "#/r/Outer"}}},
                      "/v2/b": {"post": {"operationId": "b", "requestBody": {"$ref": "#/r/Unused"}}}},
                     "components": {"schemas": {
                      "Outer": {"properties": {
                        "name": NULLABLE, "key": {"type": "string"},
                        "inner": {"type": "array", "items": {"$ref": "#/r/Inner"}},
                        "v1compat_x": {"hidden_from_schema": true, "anyOf": [{"type": "null"}]}}},
                      "Inner": {"properties": {
                        "note": NULLABLE, "outer": {"$ref": "#/r/Outer"}}},
                      "Unused": {"properties": {"x": NULLABLE}}}}}
                    """
                            .replace("NULLABLE", NULLABLE)
                            .replace("#/r/", "#/components/schemas/"));

    private final JsonObject registry =
            Json.parse(
                    """
                    {"api": [
                      {"route": "PATCH /v2/a", "status": "planned"},
                      {"route": "POST /v2/b", "status": "excluded"}]}
                    """);

    private final JsonObject behaviour =
            Json.parse(
                    """
                    {"sources": {
                       "stack": {"how": "measured", "what": "A local API", "date": "2026-12-22"},
                       "code": {"how": "read", "what": "The API's code", "date": "2026-12-16"}},
                     "facts": [
                       {"id": "one", "finding": "It does.", "sources": ["stack"]},
                       {"id": "two", "finding": "It may.", "sources": ["code"],
                        "liveCheck": "Send it.", "correction": "fix"}],
                     "nulls": [
                       {"field": "Inner.note", "null": "ignored", "source": "code"},
                       {"field": "Outer.name", "null": "clears", "source": "stack"}]}
                    """);

    private List<String> check() {
        return Behaviour.check(behaviour, spec, registry, Set.of("fix"));
    }

    private void assertOnlyProblem(String expected) {
        List<String> problems = check();
        assertEquals(1, problems.size(), problems::toString);
        assertTrue(problems.get(0).contains(expected), problems.get(0));
    }

    private JsonObject item(String list, int index) {
        return behaviour.getAsJsonArray(list).get(index).getAsJsonObject();
    }

    @Test
    void acceptsACompleteRecord() {
        assertEquals(List.of(), check());
    }

    @Test
    void asksForAnUndecidedNullableFieldOfARequest() {
        behaviour.getAsJsonArray("nulls").remove(0);
        assertOnlyProblem("Inner.note is nullable in a request. Record what null does.");
    }

    @Test
    void reportsANullRowThatNoRequestHas() {
        JsonObject row = item("nulls", 1).deepCopy();
        row.addProperty("field", "Unused.x");
        behaviour.getAsJsonArray("nulls").add(row);
        assertOnlyProblem("Unused.x is not a nullable field of a request.");
    }

    @Test
    void reportsRepeatedRows() {
        JsonArray nulls = behaviour.getAsJsonArray("nulls");
        nulls.add(nulls.get(0).deepCopy());
        assertOnlyProblem("Inner.note is listed twice.");
        nulls.remove(2);
        behaviour.getAsJsonArray("facts").add(item("facts", 0).deepCopy());
        assertOnlyProblem("one is listed twice.");
    }

    @ParameterizedTest
    @CsvSource({
        "null, erased, 'null must be clears, ignored or rejected'",
        "source, memory, unknown source memory",
        "colour, red, must have exactly the keys"
    })
    void reportsAWrongNullRow(String key, String value, String expected) {
        item("nulls", 0).addProperty(key, value);
        assertOnlyProblem(expected);
    }

    @ParameterizedTest
    @CsvSource({
        "liveCheck, , no measurement supports it. Say what to check live.",
        "correction, other, unknown correction other",
        "finding, '', needs an id and a finding",
        "colour, red, unknown key colour"
    })
    void reportsAWrongFact(String key, String value, String expected) {
        if (value == null) {
            item("facts", 1).remove(key);
        } else {
            item("facts", 1).addProperty(key, value);
        }
        assertOnlyProblem(expected);
    }

    @Test
    void reportsAFactWithoutAKnownSource() {
        item("facts", 0).getAsJsonArray("sources").add("memory");
        assertOnlyProblem("unknown source memory");
        item("facts", 0).add("sources", new JsonArray());
        assertOnlyProblem("needs a source");
    }

    @ParameterizedTest
    @CsvSource({
        "how, guessed, 'how must be measured, reported or read'",
        "date, yesterday, date must be a day",
        "what, '', needs what it is",
    })
    void reportsAWrongSource(String key, String value, String expected) {
        behaviour.getAsJsonObject("sources").getAsJsonObject("stack").addProperty(key, value);
        assertTrue(check().stream().anyMatch(p -> p.contains(expected)), check()::toString);
    }
}
